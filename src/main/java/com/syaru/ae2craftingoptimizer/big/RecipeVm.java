package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * ACO's planner: the whole recipe graph of the order (every pattern of every key, its slots with their substitutes,
 * every product of a craft, emitters, cycles) planned on whole-key pools ({@link RecipePass}): the full amount, else
 * (with {@code craftLess}) the binary search for the largest amount that plans with nothing missing, else a simulation
 * of the full amount that records what is missing. An attempt is a greedy pass (each key's first pattern), and, where
 * something went missing and a key has several patterns, a careful pass that shares the demand between them
 * ({@link RecipeChoice}), unless no choice can plan it ({@link RecipeBound}). The simulation is the greedy pass, each
 * key's first pattern with what it lacks, as AE2 simulates an order it cannot plan. A key's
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
        RecipePass greedy = pass(RecipePass.GREEDY);
        if (greedy.plan(amount)) {
            return RecipePlan.build(greedy, amount, false);
        }
        RecipeBound bound = new RecipeBound(run, ledger(), greedy);
        RecipePass careful = careful(amount, bound);
        if (careful != null && !careful.missing()) {
            return RecipePlan.build(careful, amount, false);
        }
        BigPlan less = craftLess ? search(amount, bound) : null;
        return less != null ? less : RecipePlan.build(greedy, amount, true);
    }

    /** The binary search for the largest amount below {@code amount} that plans with nothing missing. */
    private BigPlan search(BigInteger amount, RecipeBound bound) throws PlanCancelled {
        BigInteger success = BigInteger.ZERO;
        RecipePass found = null;
        for (int bit = amount.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            RecipePass pass = test.compareTo(amount) < 0 ? attempt(test, bound) : null;
            if (pass != null && !pass.missing()) {
                success = test;
                found = pass;
            }
        }
        return found == null ? null : RecipePlan.build(found, success, false);
    }

    /** A pass of {@code amount} that ends at the first thing that goes missing: greedy, else careful. */
    private RecipePass attempt(BigInteger amount, RecipeBound bound) throws PlanCancelled {
        RecipePass greedy = pass(RecipePass.GREEDY | RecipePass.QUICK);
        if (greedy.plan(amount)) {
            return greedy;
        }
        RecipePass careful = careful(amount, bound);
        return careful == null ? greedy : careful;
    }

    /**
     * The careful pass of {@code amount}, ended at the first thing that goes missing, or null where no key has two usable
     * patterns or no choice can plan it with nothing missing ({@link RecipeBound}).
     */
    private RecipePass careful(BigInteger amount, RecipeBound bound) throws PlanCancelled {
        if (!run.graph().branches() || bound.rules(amount)) {
            return null;
        }
        RecipePass careful = pass(RecipePass.CAREFUL | RecipePass.QUICK);
        careful.plan(amount);
        return careful;
    }

    private RecipeLedger ledger() {
        return new RecipeLedger(network, run.graph().nodes().key(0), world);
    }

    private RecipePass pass(int mode) {
        return new RecipePass(run, ledger(), mode);
    }
}
