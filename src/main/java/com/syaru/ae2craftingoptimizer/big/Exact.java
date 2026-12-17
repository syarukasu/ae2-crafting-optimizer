package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** Overflow-aware long arithmetic: -1 stands for a result beyond a long (every operand is non-negative). */
final class Exact {
    static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private Exact() {
    }

    static long add(long a, long b) {
        long sum = a + b;
        return a < 0 || b < 0 || sum < 0 ? -1 : sum;
    }

    /** Whether {@code value} exceeds a long. */
    static boolean wide(BigInteger value) {
        return value.compareTo(LONG_MAX) > 0;
    }
}
