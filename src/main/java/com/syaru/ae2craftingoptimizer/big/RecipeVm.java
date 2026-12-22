package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * ACO's planner: the whole recipe graph of the order (every pattern of every key, its slots with their substitutes,
 * every product of a craft, emitters, cycles) planned on whole-key pools ({@link RecipePass}): the full amount, else
 * (with {@code craftLess}) the binary search for the largest amount that plans with nothing missing, else a simulation
 * of the full amount that records what is missing (the full amount's own pass, whole). An attempt is a greedy pass, and,
 * where something went missing and a key has several patterns, a careful pass that shares the demand between them
 * ({@link RecipeChoice}). A key's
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
        RecipePass full = attempt(amount, craftLess);
        if (!full.missing()) {
            return RecipePlan.build(full, amount, false);
        }
        BigPlan less = craftLess ? search(amount) : null;
        if (less != null) {
            return less;
        }
        return RecipePlan.build(craftLess ? attempt(amount, false) : full, amount, true);
    }

    /** The binary search for the largest amount below {@code amount} that plans with nothing missing. */
    private BigPlan search(BigInteger amount) throws PlanCancelled {
        BigInteger success = BigInteger.ZERO;
        RecipePass found = null;
        for (int bit = amount.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            RecipePass pass = test.compareTo(amount) < 0 ? attempt(test, true) : null;
            if (pass != null && !pass.missing()) {
                success = test;
                found = pass;
            }
        }
        return found == null ? null : RecipePlan.build(found, success, false);
    }

    /**
     * The pass of {@code amount}: the greedy pass when nothing goes missing in it or no key has two usable patterns, else
     * the careful pass, which shares the demand between patterns; what goes missing in it is the simulation's.
     * {@code quick}: only whether nothing goes missing is wanted, so a pass ends at the first thing that does.
     */
    private RecipePass attempt(BigInteger amount, boolean quick) throws PlanCancelled {
        boolean branches = run.graph().branches();
        RecipePass greedy = pass(RecipePass.GREEDY | (quick || branches ? RecipePass.QUICK : 0));
        if (greedy.plan(amount) || !branches) {
            return greedy;
        }
        RecipePass careful = pass(RecipePass.CAREFUL | (quick ? RecipePass.QUICK : 0));
        careful.plan(amount);
        return careful;
    }

    private RecipePass pass(int mode) {
        return new RecipePass(run, new RecipeLedger(network, run.graph().nodes().key(0), world), mode);
    }
}
