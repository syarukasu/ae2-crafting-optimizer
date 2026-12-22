package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * One plan's safety bound and cancel check: the node visits it may take over all its passes and probes, past which
 * it is too complex, and its order's cancel. An interrupted planner thread ({@code Future.cancel(true)}) ends the
 * plan as cancelled at the next visit, before the bound is looked at, so a cancelled order never reads as too complex.
 * Also the long check of the plan's amounts ({@link #outside}).
 */
final class Guard {
    private final long limit;
    private long steps;

    Guard(long limit) {
        this.limit = limit;
    }

    /** Whether {@code value} lies outside the range of {@code long}. */
    static boolean outside(BigInteger value) {
        return value.bitLength() > Long.SIZE - 1;
    }

    /** One more node visit. */
    void step() throws TooComplex {
        step(1);
    }

    /** {@code visits} more node visits' work (a copy of a pass's tables counts as the visits it costs). */
    void step(long visits) throws TooComplex {
        steps += visits;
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
