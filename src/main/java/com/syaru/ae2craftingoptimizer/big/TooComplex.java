package com.syaru.ae2craftingoptimizer.big;

/**
 * An attempt abandoned before it ended: past the step budget (AE2 would loop just as long), or cancelled (its planner
 * thread was interrupted, as AE2's {@code handlePausing} stops on an interrupt). The two are told apart
 * ({@link #cancelled}): a cancelled order is over, while a plan over budget goes to the recipe VM or ends as too
 * complex.
 */
public final class TooComplex extends Exception {
    static final TooComplex INSTANCE = new TooComplex("crafting plan exceeds the step budget", false);
    static final TooComplex CANCELLED = new TooComplex("crafting calculation cancelled", true);
    private static final long serialVersionUID = 1L;
    private final boolean cancel;

    private TooComplex(String message, boolean cancel) {
        super(message, null, false, false);
        this.cancel = cancel;
    }

    /** Whether the attempt ended because its order was cancelled, not because it was over budget. */
    boolean cancelled() {
        return cancel;
    }
}
