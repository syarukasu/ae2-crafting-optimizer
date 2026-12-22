package com.syaru.ae2craftingoptimizer.big;

/**
 * The node visits a recipe plan may take over all its passes and probes; past it the plan is too complex. An
 * interrupted planner thread (a cancelled order) ends the plan as cancelled at the next visit, before the budget.
 */
final class RecipeBudget {
    private final long limit;
    private long steps;

    RecipeBudget(long limit) {
        this.limit = limit;
    }

    void step() throws TooComplex {
        steps++;
        if (Thread.currentThread().isInterrupted()) {
            throw TooComplex.CANCELLED;
        }
        if (steps > limit) {
            throw TooComplex.INSTANCE;
        }
    }

    long steps() {
        return steps;
    }
}
