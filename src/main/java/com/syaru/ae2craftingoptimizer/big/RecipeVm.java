package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * ACO's planner: the whole recipe graph of the order (every pattern of every key, its slots with their substitutes,
 * every product of a craft, emitters, cycles) planned on whole-key pools ({@link RecipePass}): the full amount, else
 * (with {@code craftLess}) the binary search for the largest amount that plans with nothing missing, else a simulation
 * of the full amount that records what is missing. An attempt is a greedy pass, and, where something went missing and
 * a key has several patterns, a careful pass that shares the demand between them ({@link RecipeChoice}). A key's
 * requests from every path are one demand, so a diamond of any depth plans in one visit per key, never one per path.
 */
final class RecipeVm {
    private final RecipeRun run;
    private final BigStock network;
    private final PlanWorld world;

    /** What a plan is asked: whether it may plan less than the amount, and its bound in node visits. */
    record Ask(boolean craftLess, long budget) {
    }

    private RecipeVm(RecipeRun run, BigStock network, PlanWorld world) {
        this.run = run;
        this.network = network;
        this.world = world;
    }

    /** The plan of {@code amount}; too complex when the graph is too large to compile or the plan passes its bound. */
    static BigPlan plan(BigCalculation calc, BigStock network, BigInteger amount, Ask ask) {
        RecipeGraph graph = graph(calc.world(), calc);
        if (graph == null) {
            return BigPlan.tooComplex(calc.what(), amount);
        }
        BitSet running = RecipeViable.running(graph, new RecipeLedger(network, calc.what(), calc.world()));
        RecipeRun run = new RecipeRun(graph, new Guard(ask.budget()), calc.policies(), running);
        RecipeVm vm = new RecipeVm(run, network, calc.world());
        try {
            return vm.run(amount, ask.craftLess());
        } catch (TooComplex abandoned) {
            return abandoned.cancelled() ? BigPlan.cancelled(calc.what(), amount)
                    : BigPlan.tooComplex(calc.what(), amount);
        }
    }

    /** The graph of the calculation's key: the one cached for the world's provider generation, else compiled now. */
    private static RecipeGraph graph(PlanWorld world, BigCalculation calc) {
        RecipeGraph cached = RecipeCache.get(world.service(), world.generation(), calc.what());
        if (cached != null) {
            return cached;
        }
        RecipeGraph graph = RecipeGraph.compile(world, calc.what());
        if (graph != null) {
            RecipeCache.put(world.service(), world.generation(), calc.what(), graph);
        }
        return graph;
    }

    private BigPlan run(BigInteger amount, boolean craftLess) throws TooComplex {
        RecipePass full = attempt(amount);
        if (full != null) {
            return RecipePlan.build(full, amount, false);
        }
        BigPlan less = craftLess ? search(amount) : null;
        return less != null ? less : simulation(amount);
    }

    /** The binary search for the largest amount below {@code amount} that plans with nothing missing. */
    private BigPlan search(BigInteger amount) throws TooComplex {
        BigInteger success = BigInteger.ZERO;
        RecipePass found = null;
        for (int bit = amount.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            RecipePass pass = test.compareTo(amount) < 0 ? attempt(test) : null;
            if (pass != null) {
                success = test;
                found = pass;
            }
        }
        return found == null ? null : RecipePlan.build(found, success, false);
    }

    /** A pass of {@code amount} with nothing missing, or null. */
    private RecipePass attempt(BigInteger amount) throws TooComplex {
        RecipePass greedy = pass(RecipePass.GREEDY);
        if (greedy.plan(amount)) {
            return greedy;
        }
        if (!run.graph().branches()) {
            return null;
        }
        RecipePass careful = pass(RecipePass.CAREFUL);
        return careful.plan(amount) ? careful : null;
    }

    /** The full amount with what goes missing recorded, the demand shared between patterns where a key has several. */
    private BigPlan simulation(BigInteger amount) throws TooComplex {
        RecipePass pass = pass(run.graph().branches() ? RecipePass.CAREFUL : RecipePass.GREEDY);
        pass.plan(amount);
        return RecipePlan.build(pass, amount, true);
    }

    private RecipePass pass(int mode) {
        return new RecipePass(run, new RecipeLedger(network, run.graph().nodes().key(0), world), mode);
    }
}
