package com.syaru.ae2craftingoptimizer.big;

import java.util.concurrent.atomic.LongAdder;

/** Counters of the planner engines since start (diagnostics and fixtures; never read by planning). */
public final class PlannerStats {
    /** Whole plans made on the DAG VM. */
    public static final LongAdder PLANS = new LongAdder();
    /** Subtree requests planned on the DAG VM. */
    public static final LongAdder SUBTREES = new LongAdder();
    /** Galloping batches committed in branches of keys with several patterns. */
    public static final LongAdder BATCHES = new LongAdder();
    /** Whole plans made on the recipe VM ({@code RecipeVm}). */
    public static final LongAdder RECIPES = new LongAdder();

    private PlannerStats() {
    }

    /** Resets every counter (fixtures). */
    public static void reset() {
        PLANS.reset();
        SUBTREES.reset();
        BATCHES.reset();
        RECIPES.reset();
    }
}
