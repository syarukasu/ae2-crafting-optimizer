package com.syaru.ae2craftingoptimizer.unified.plan;

/**
 * The time the server thread may spend in one tick on planning orders again as they start ({@link StartPlans}), whatever
 * number of them starts in it. A planning in progress is not broken off: a tick may go over by the last one. Server thread
 * only.
 */
final class StartBudget {
    private final long most;
    private long tick = Long.MIN_VALUE;
    private long spent;

    /** At most {@code most} nanoseconds a tick. */
    StartBudget(long most) {
        this.most = most;
    }

    /** What is left of it in tick {@code now}, 0 or more. */
    long left(long now) {
        if (tick != now) {
            tick = now;
            spent = 0L;
        }
        return Math.max(0L, most - spent);
    }

    /** {@code nanos} of the last tick asked for were spent. */
    void spend(long nanos) {
        spent += Math.max(0L, nanos);
    }
}
