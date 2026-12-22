package com.syaru.ae2craftingoptimizer.big;

/**
 * A plan abandoned before it ended: past its safety bound ({@link Guard}), or cancelled (its planner thread was
 * interrupted). The two are told apart ({@link #cancelled}): a cancelled order is over, a plan past the bound ends as
 * too complex.
 */
public final class TooComplex extends Exception {
    static final TooComplex INSTANCE = new TooComplex("crafting plan exceeds the planner bound", false);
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
