package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * One planning attempt's budget and long check. Every product or sum that AE2 computes in {@code long}
 * goes through here, and any result outside the long range marks the attempt as one AE2 could not run.
 */
final class Guard {
    private final long limit;
    private long steps;
    private boolean wide;

    Guard(long limit) {
        this.limit = limit;
    }

    /** Whether {@code value} lies outside the range of {@code long}. */
    static boolean outside(BigInteger value) {
        return value.bitLength() > Long.SIZE - 1;
    }

    BigInteger mul(BigInteger a, BigInteger b) {
        return note(a.multiply(b));
    }

    BigInteger add(BigInteger a, BigInteger b) {
        return note(a.add(b));
    }

    BigInteger note(BigInteger value) {
        if (outside(value)) {
            wide = true;
        }
        return value;
    }

    /**
     * One more node or process request. Once the planner thread was interrupted (its order was cancelled, as AE2's
     * {@code handlePausing} stops on an interrupt) the attempt ends as cancelled, before the budget is looked at, so
     * that a cancelled order never reads as too complex; past the budget it ends as too complex.
     */
    void step() throws TooComplex {
        steps++;
        if (Thread.currentThread().isInterrupted()) {
            throw TooComplex.CANCELLED;
        }
        if (steps > limit) {
            throw TooComplex.INSTANCE;
        }
    }

    boolean wide() {
        return wide;
    }

    /** The steps this attempt has left of its budget (the next attempt of the same plan may take them). */
    long left() {
        return Math.max(limit - steps, 0L);
    }

    /** Puts back the long check as it was before a galloping batch that is discarded. */
    void restoreWide(boolean before) {
        wide = before;
    }
}
