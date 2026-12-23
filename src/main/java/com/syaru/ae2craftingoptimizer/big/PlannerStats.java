package com.syaru.ae2craftingoptimizer.big;

import java.util.concurrent.atomic.LongAdder;

/** Counters of the planner since start (diagnostics and fixtures; never read by planning). */
public final class PlannerStats {
    /** Plans made ({@code RecipeVm}). */
    public static final LongAdder PLANS = new LongAdder();
    /** Orders shown short whose whole amount no choice of patterns can plan, as a proof showed ({@code RecipeVm}). */
    public static final LongAdder PROVED = new LongAdder();

    private PlannerStats() {
    }

    /** Resets every counter (fixtures). */
    public static void reset() {
        PLANS.reset();
        PROVED.reset();
    }
}
