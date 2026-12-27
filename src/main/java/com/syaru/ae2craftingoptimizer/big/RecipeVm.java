package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * ACO's planner: the whole recipe graph of the order (every pattern of every key, its slots with their substitutes,
 * every product of a craft, emitters, cycles) planned on whole-key pools ({@link RecipePass}): the full amount, else
 * (with {@code craftLess}) the binary search for the largest amount that plans with nothing missing, else a simulation
 * of the full amount that records what is missing. An attempt is a greedy pass (each key's first pattern), and, where
 * something went missing and a key has several patterns, a pass that shares each key's demand between its patterns as
 * a mix found by pricing the leaves says ({@link RecipeMix}), unless the prices prove no choice can plan it
 * ({@link RecipeBound}). The simulation is the greedy pass, each key's first pattern with what it lacks, as AE2
 * simulates an order it cannot plan. A key's
 * requests from every path are one demand, so a diamond of any depth plans in one visit per key, never one per path.
 * An attempt that falls short is made again without the first of the order's patterns it crafted, in turn, as AE2 tries
 * an order's patterns and drops one that cannot make it, and then once more counting loops before the stock
 * ({@link RecipeRun.Trials}); the best attempt is kept.
 */
final class RecipeVm {
    private static final BigInteger NEAR = BigInteger.valueOf(63);
    private final RecipeRun run;
    private final BigStock network;
    private final PlanWorld world;

    private RecipeVm(RecipeRun run, BigStock network, PlanWorld world) {
        this.run = run;
        this.network = network;
        this.world = world;
    }

    /** The plan of {@code amount}, or cancelled when its order was cancelled while it was planned. */
    static BigPlan plan(BigCalculation calc, BigStock network, BigInteger amount, boolean craftLess) {
        try {
            RecipeGraph graph = graph(calc.world(), calc);
            BitSet running = RecipeViable.running(graph, new RecipeLedger(network, calc.what(), calc.world()));
            RecipeVm vm = new RecipeVm(new RecipeRun(graph, calc.policies(), running), network, calc.world());
            Chosen chosen = vm.run(amount, craftLess);
            Chosen best = fallsShort(chosen, amount) ? vm.otherWayRound(calc, amount, craftLess, chosen) : chosen;
            return RecipePlan.build(best.pass(), best.amount(), best.simulate());
        } catch (PlanCancelled cancelled) {
            return BigPlan.cancelled(calc.what(), amount);
        }
    }

    /** The graph of the calculation's key: the one cached for the world's provider generation, else compiled now. */
    private static RecipeGraph graph(PlanWorld world, BigCalculation calc) throws PlanCancelled {
        RecipeGraph cached = RecipeCache.get(world.service(), world.generation(), calc.what());
        if (cached != null) {
            return cached;
        }
        RecipeGraph graph = RecipeGraph.compile(world, calc.what());
        RecipeCache.put(world.service(), world.generation(), calc.what(), graph);
        return graph;
    }

    /**
     * The plan of {@code amount}, made again without the loops a plan counted on that the job may not close as planned
     * ({@link RecipeLoops}), until it counts on none: each round bans at least one more loop gift, so it ends.
     */
    private Chosen run(BigInteger amount, boolean craftLess) throws PlanCancelled {
        Chosen chosen = choose(amount, craftLess);
        while (!chosen.simulate() && run.trials().ban(RecipeLoops.unsafe(chosen.pass()))) {
            chosen = choose(amount, craftLess);
        }
        return chosen;
    }

    /**
     * Where {@code lacking}, the best attempt, falls short and no proof says every choice does: the plan by the crafts AE2's
     * paths find ({@link RecipeReach}), on the graph with its cycles cut as they go round them ({@link RecipeCuts}), or by
     * any on that graph; {@code lacking} where that is no better.
     */
    private Chosen otherWayRound(BigCalculation calc, BigInteger amount, boolean craftLess, Chosen lacking)
            throws PlanCancelled {
        double[] crafts = run.trials().ruled() ? new double[0] : RecipeReach.crafts(run, ledger(), amount);
        if (crafts.length == 0) {
            return lacking;
        }
        RecipeGraph graph = RecipeCuts.along(run.graph(), world, crafts);
        BitSet running = RecipeViable.running(graph, new RecipeLedger(network, calc.what(), world));
        RecipeVm there = new RecipeVm(new RecipeRun(graph, calc.policies(), running), network, world);
        RecipePass pass = there.pass(RecipeCuts.shares(graph, crafts), false);
        if (pass.plan(amount) && RecipeLoops.unsafe(pass).isEmpty()) {
            return new Chosen(pass, amount, false);
        }
        return better(there.run(amount, craftLess), lacking);
    }
    /** The pass a plan is built from: of {@code amount}, a simulation where {@code simulate}. */
    private record Chosen(RecipePass pass, BigInteger amount, boolean simulate) {
    }

    private Chosen choose(BigInteger amount, boolean craftLess) throws PlanCancelled {
        Chosen best = dropBranches(amount, craftLess, tryPlan(amount, craftLess));
        if (fallsShort(best, amount)) {
            run.trials().loopFirst(true);
            best = better(tryPlan(amount, craftLess), best);
            run.trials().loopFirst(false);
        }
        return best;
    }

    /** While the attempt falls short, drops the first of the order's patterns it crafted and tries again; the best. */
    private Chosen dropBranches(BigInteger amount, boolean craftLess, Chosen first) throws PlanCancelled {
        Chosen best = first;
        int proc = fallsShort(first, amount) ? crafted(first.pass()) : -1;
        while (proc >= 0) {
            run.trials().drop(proc);
            if (run.first(0) < 0) {
                break;
            }
            Chosen next = tryPlan(amount, craftLess);
            best = better(next, best);
            proc = fallsShort(next, amount) ? crafted(next.pass()) : -1;
        }
        run.trials().restore();
        return best;
    }

    private static boolean fallsShort(Chosen chosen, BigInteger amount) {
        return chosen.simulate() || !chosen.amount().equals(amount);
    }

    /** {@code next} where it plans more than {@code best} (a plan beats a simulation), else {@code best}. */
    private static Chosen better(Chosen next, Chosen best) {
        boolean more = next.amount().compareTo(best.amount()) > 0;
        boolean wins = next.simulate() ? best.simulate() && more : best.simulate() || more;
        return wins ? next : best;
    }

    /** The first of the order's patterns {@code pass} crafted that is not dropped yet, or -1. */
    private int crafted(RecipePass pass) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        for (int proc = nodes.procFrom().getInt(0); proc < nodes.procTo().getInt(0); proc++) {
            if (!run.trials().dropped(proc) && pass.table().get(RecipeTable.CRAFTS, proc).signum() > 0) {
                return proc;
            }
        }
        return -1;
    }

    private Chosen tryPlan(BigInteger amount, boolean craftLess) throws PlanCancelled {
        RecipePass greedy = pass(null, false);
        if (greedy.plan(amount)) {
            return new Chosen(greedy, amount, false);
        }
        RecipeBound bound = new RecipeBound(run, ledger(), greedy);
        RecipeMix mix = new RecipeMix(run, ledger(), greedy);
        RecipePass mixed = mixed(amount, bound, mix, craftLess);
        if (mixed != null) {
            return new Chosen(mixed, amount, false);
        }
        count(amount, bound);
        Chosen less = craftLess ? less(amount, bound, mix) : null;
        return less != null ? less : new Chosen(greedy, amount, true);
    }

    /** Counts an order shown short that no choice of patterns can plan ({@link PlannerStats#PROVED}), once. */
    private void count(BigInteger amount, RecipeBound bound) throws PlanCancelled {
        if (!run.trials().retrying() && (!run.graph().branches() || bound.rules(amount))) {
            run.trials().rule(bound.rules(amount));
            PlannerStats.PROVED.increment();
        }
    }

    /**
     * The pass of {@code amount} by the shares of a mix, where a key has a choice and the bound does not rule it out;
     * for {@code CRAFT_LESS} ({@code whole}) the program solved whole ({@link RecipeMix#solve}).
     */
    private RecipePass mixed(BigInteger amount, RecipeBound bound, RecipeMix mix, boolean whole) throws PlanCancelled {
        boolean open = run.graph().branches() && !bound.rules(amount);
        return open ? mix.solve(amount, bound, shares -> exact(pass(shares, false), amount), whole) : null;
    }

    /**
     * The largest amount below {@code amount} that plans with nothing missing. Where the bound proved the whole amount
     * short: the most it leaves possible if a mix plans it (every larger amount is proved short), the program solved
     * whole there (unless it was for the whole amount already) so its proofs close in on the most it can plan; then that
     * most, if the solved mix's shares plan it; else the search ({@link #search}).
     */
    private Chosen less(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        BigInteger most = bound.limit(amount);
        boolean open = below(most, amount);
        RecipePass whole = open && mix.reach() == null ? whole(most, bound, mix) : null;
        if (whole != null) {
            return new Chosen(whole, most, false);
        }
        Chosen closest = open ? closest(bound.limit(amount), mix) : null;
        return closest != null ? closest : search(amount, bound, mix);
    }

    /** Whether a key has a choice and the bound left {@code most}, below {@code amount} but above zero, possible. */
    private boolean below(BigInteger most, BigInteger amount) {
        return run.graph().branches() && most.signum() > 0 && most.compareTo(amount) < 0;
    }

    /** The plan of {@code most} (above none) by the shares of the mix the program was solved to, where they plan it. */
    private Chosen closest(BigInteger most, RecipeMix mix) throws PlanCancelled {
        boolean open = mix.reach() != null && most.signum() > 0;
        RecipePass shared = open ? planned(pass(mix.shares(), RecipePass.QUICK), most) : null;
        return shared != null ? new Chosen(shared, most, false) : null;
    }

    /** The pass of {@code most} by a mix of the program solved whole there ({@link RecipeMix#solve}), or null. */
    private RecipePass whole(BigInteger most, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        return mix.solve(most, bound, shares -> exact(pass(shares, false), most), true);
    }

    /**
     * The binary search for the largest amount below {@code amount} that plans with nothing missing, by each key's first
     * pattern, else by the mix's shares, else by a mix of that amount; an amount the bound proves short is not tried.
     */
    private Chosen search(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        BigInteger success = BigInteger.ZERO;
        RecipePass found = null;
        for (int bit = amount.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            RecipePass pass = test.compareTo(amount) < 0 && !bound.rules(test) ? attempt(test, bound, mix) : null;
            if (pass != null) {
                success = test;
                found = pass;
            }
        }
        return found == null ? null : new Chosen(found, success, false);
    }

    /**
     * A pass of {@code amount} with nothing missing (each key's first pattern, else by the mix's shares so far, else by
     * a mix of {@code amount}; after border rounds ran, the shares' local moves first ({@link RecipeMix#settled}), and a
     * mix only below 63/64 of the reach of their last mix ({@link RecipeMix#reach}: above it lie amounts those rounds
     * could not decide, and the last 1/64 below it is what whole crafts take of a mix that fits, as its exact passes
     * are tried, {@link RecipeBorder}), or null.
     */
    private RecipePass attempt(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        RecipePass greedy = planned(pass(null, RecipePass.QUICK), amount);
        if (greedy != null || !run.graph().branches()) {
            return greedy;
        }
        RecipePass shared = planned(pass(mix.shares(), RecipePass.QUICK), amount);
        return shared != null ? shared : solved(amount, bound, mix);
    }

    /**
     * A pass of {@code amount} with nothing missing by a mix of it; after border rounds ran, by the local moves of their
     * last mix's shares first, and by a new mix only below 63/64 of their reach ({@link #attempt}); or null.
     */
    private RecipePass solved(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        BigInteger reach = mix.reach();
        RecipePass settled = reach == null ? null : mix.settled(shares -> exact(pass(shares, false), amount));
        boolean open = reach == null || settled == null && amount.shiftLeft(6).compareTo(reach.multiply(NEAR)) <= 0;
        return open ? mix.solve(amount, bound, shares -> exact(pass(shares, false), amount)) : settled;
    }

    /** {@code pass} once it planned {@code amount}, whatever went missing. */
    private static RecipePass exact(RecipePass pass, BigInteger amount) throws PlanCancelled {
        pass.plan(amount);
        return pass;
    }

    /** {@code pass} where it plans {@code amount} with nothing missing, else null. */
    private static RecipePass planned(RecipePass pass, BigInteger amount) throws PlanCancelled {
        return pass.plan(amount) ? pass : null;
    }

    private RecipeLedger ledger() {
        return new RecipeLedger(network, run.graph().nodes().key(0), world);
    }

    private RecipePass pass(RecipeShares shares, boolean quick) {
        return new RecipePass(run, ledger(), shares, quick);
    }
}
