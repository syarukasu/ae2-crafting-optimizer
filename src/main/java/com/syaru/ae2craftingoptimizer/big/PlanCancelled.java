package com.syaru.ae2craftingoptimizer.big;

/**
 * A plan abandoned because its order was cancelled: its planner thread was interrupted ({@code Future.cancel(true)},
 * or the server stopping its planner threads). The only way a plan ends before it is made: no count of steps, keys or
 * slots stops one.
 */
public final class PlanCancelled extends Exception {
    static final PlanCancelled INSTANCE = new PlanCancelled();
    private static final long serialVersionUID = 1L;

    private PlanCancelled() {
        super("crafting calculation cancelled", null, false, false);
    }

    /**
     * One more step of a plan (a node visit, a round): it ends here once its planner thread was interrupted. No count
     * of steps ends one.
     */
    static void check() throws PlanCancelled {
        if (Thread.currentThread().isInterrupted()) {
            throw INSTANCE;
        }
    }
}
