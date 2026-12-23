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
 */
final class RecipeVm {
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
            return vm.run(amount, craftLess);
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

    private BigPlan run(BigInteger amount, boolean craftLess) throws PlanCancelled {
        RecipePass greedy = pass(null, false);
        if (greedy.plan(amount)) {
            return RecipePlan.build(greedy, amount, false);
        }
        RecipeBound bound = new RecipeBound(run, ledger(), greedy);
        RecipeMix mix = new RecipeMix(run, ledger(), greedy);
        RecipePass mixed = mixed(amount, bound, mix);
        if (mixed != null) {
            return RecipePlan.build(mixed, amount, false);
        }
        BigPlan less = craftLess ? less(amount, bound, mix) : null;
        return less != null ? less : RecipePlan.build(greedy, amount, true);
    }

    /** The pass of {@code amount} by the shares of a mix, where a key has a choice and the bound does not rule it out. */
    private RecipePass mixed(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        boolean open = run.graph().branches() && !bound.rules(amount);
        return open ? mix.solve(amount, bound, shares -> exact(pass(shares, false), amount)) : null;
    }

    /**
     * The largest amount below {@code amount} that plans with nothing missing ({@link #search}), the mix first made for
     * the most the bound leaves possible where the bound proved the whole amount short.
     */
    private BigPlan less(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        BigInteger most = bound.limit(amount);
        if (run.graph().branches() && most.signum() > 0 && most.compareTo(amount) < 0) {
            mix.solve(most, bound, shares -> exact(pass(shares, false), most));
        }
        return search(amount, bound, mix);
    }

    /**
     * The binary search for the largest amount below {@code amount} that plans with nothing missing, by each key's first
     * pattern, else by the mix's shares, else by a mix of that amount; an amount the bound proves short is not tried.
     */
    private BigPlan search(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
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
        return found == null ? null : RecipePlan.build(found, success, false);
    }

    /**
     * A pass of {@code amount} with nothing missing (each key's first pattern, else by the mix's shares so far, else by
     * a mix of {@code amount}), or null.
     */
    private RecipePass attempt(BigInteger amount, RecipeBound bound, RecipeMix mix) throws PlanCancelled {
        RecipePass greedy = planned(pass(null, RecipePass.QUICK), amount);
        if (greedy != null || !run.graph().branches()) {
            return greedy;
        }
        RecipePass shared = planned(pass(mix.shares(), RecipePass.QUICK), amount);
        return shared != null ? shared : mix.solve(amount, bound, shares -> exact(pass(shares, false), amount));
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
