package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * A plan's cancel check: an interrupted planner thread ({@code Future.cancel(true)}, or the server stopping) ends the
 * plan as cancelled at its next node visit. No count of visits ends a plan. Also the long check of a plan's amounts
 * ({@link #outside}).
 */
final class Guard {
    private Guard() {
    }

    /** Whether {@code value} lies outside the range of {@code long}. */
    static boolean outside(BigInteger value) {
        return value.bitLength() > Long.SIZE - 1;
    }

    /** One more node visit: cancelled when the planner thread was interrupted. */
    static void check() throws PlanCancelled {
        if (Thread.currentThread().isInterrupted()) {
            throw PlanCancelled.INSTANCE;
        }
    }
}
