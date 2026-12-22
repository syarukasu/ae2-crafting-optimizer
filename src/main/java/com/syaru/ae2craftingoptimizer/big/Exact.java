package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** Overflow-aware long sums and products (-1 stands for a result beyond a long; every operand is non-negative) and exact ceilings. */
final class Exact {
    private Exact() {
    }

    static long add(long a, long b) {
        long sum = a + b;
        return a < 0 || b < 0 || sum < 0 ? -1 : sum;
    }

    static long mul(long a, long b) {
        long high = Math.multiplyHigh(a, b);
        long product = a * b;
        return a < 0 || b < 0 || high != 0 || product < 0 ? -1 : product;
    }

    /** {@code ceil(a / b)} for positive {@code b}. */
    static BigInteger ceilDiv(BigInteger a, BigInteger b) {
        BigInteger[] parts = a.divideAndRemainder(b);
        return parts[1].signum() > 0 ? parts[0].add(BigInteger.ONE) : parts[0];
    }
}
