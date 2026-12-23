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

    /** {@code ceil(a / b)} for positive {@code b}. */
    static BigInteger ceilDiv(BigInteger a, BigInteger b) {
        BigInteger[] parts = a.divideAndRemainder(b);
        return parts[1].signum() > 0 ? parts[0].add(BigInteger.ONE) : parts[0];
    }
}
