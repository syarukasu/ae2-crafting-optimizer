package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * ACO's own planner for the plans AE2's tree cannot finish in time: the whole recipe graph of the order (every
 * pattern of every key, cycles cut as AE2 cuts them, byproducts, containers, catalysts, substitutes, templates that do
 * not divide a craft) planned on whole-key pools ({@link RecipePass}), attempt for attempt as {@link BigCalculation#run}:
 * the full amount, else (with {@code craftLess}) AE2's binary search, else a simulation of the full amount. An attempt
 * is a greedy pass, and, where something went missing and a key has several patterns, a careful pass that shares the
 * demand between them ({@link RecipeChoice}). Its amounts are balanced (no key is counted twice, none taken that is not
 * made or in stock), not AE2's tree order: where AE2's plan would depend on the order of the tree's requests, this one
 * takes the visit order ({@link RecipeOrder}).
 */
final class RecipeVm {
    /** Node visits allowed over every pass and probe of one plan. */
    static final long MAX_VISITS = 50_000_000L;
    private final RecipeRun run;
    private final BigStock network;
    private final PlanWorld world;

    private RecipeVm(RecipeRun run, BigStock network, PlanWorld world) {
        this.run = run;
        this.network = network;
        this.world = world;
    }

    /** The plan on the recipe VM, or null when its graph is too large to compile. */
    static BigPlan plan(BigCalculation calc, BigStock network, BigInteger amount, boolean craftLess) {
        RecipeGraph graph = RecipeGraph.compile(calc.world(), calc.what());
        if (graph == null) {
            return null;
        }
        RecipeVm vm = new RecipeVm(new RecipeRun(graph, new RecipeBudget(MAX_VISITS)), network, calc.world());
        try {
            return vm.run(amount, craftLess);
        } catch (TooComplex abandoned) {
            return abandoned.cancelled() ? BigPlan.cancelled(calc.what(), amount)
                    : BigPlan.tooComplex(calc.what(), amount);
        }
    }

    private BigPlan run(BigInteger amount, boolean craftLess) throws TooComplex {
        RecipePass full = attempt(amount);
        if (full != null) {
            return RecipePlan.build(full, amount, false);
        }
        BigPlan less = craftLess ? search(amount) : null;
        return less != null ? less : simulation(amount);
    }

    /** AE2's binary search for the largest amount below {@code amount} that plans with nothing missing. */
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

    private BigPlan simulation(BigInteger amount) throws TooComplex {
        RecipePass pass = pass(RecipePass.GREEDY);
        pass.plan(amount);
        return RecipePlan.build(pass, amount, true);
    }

    private RecipePass pass(int mode) {
        return new RecipePass(run, new RecipeLedger(network, run.graph().nodes().key(0), world), mode);
    }
}
