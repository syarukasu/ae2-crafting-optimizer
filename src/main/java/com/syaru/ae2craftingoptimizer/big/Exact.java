package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** Exact arithmetic of a plan's amounts. */
final class Exact {
    private Exact() {
    }

    /** Whether {@code value} lies outside the range of {@code long}. */
    static boolean outside(BigInteger value) {
        return value.bitLength() > Long.SIZE - 1;
    }

    /** {@code value} within the range of {@code long}: the largest long beyond it. */
    static long clamp(BigInteger value) {
        return outside(value) ? Long.MAX_VALUE : value.longValue();
    }

    /** {@code a * b} for amounts not negative, the largest long beyond it. */
    static long times(long a, long b) {
        return Math.multiplyHigh(a, b) != 0L || a * b < 0L ? Long.MAX_VALUE : a * b;
    }

    /** {@code ceil(a / b)} for positive {@code b}. */
    static BigInteger ceilDiv(BigInteger a, BigInteger b) {
        BigInteger[] parts = a.divideAndRemainder(b);
        return parts[1].signum() > 0 ? parts[0].add(BigInteger.ONE) : parts[0];
    }
}
