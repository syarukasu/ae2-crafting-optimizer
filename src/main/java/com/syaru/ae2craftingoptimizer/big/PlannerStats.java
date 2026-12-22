package com.syaru.ae2craftingoptimizer.big;

import java.util.concurrent.atomic.LongAdder;

/** Counters of the planner since start (diagnostics and fixtures; never read by planning). */
public final class PlannerStats {
    /** Plans made ({@code RecipeVm}). */
    public static final LongAdder PLANS = new LongAdder();

    private PlannerStats() {
    }

    /** Resets every counter (fixtures). */
    public static void reset() {
        PLANS.reset();
    }
}
