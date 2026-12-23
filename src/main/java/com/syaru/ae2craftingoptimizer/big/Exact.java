package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** Exact ceilings of a division. */
final class Exact {
    private Exact() {
    }

    /** {@code ceil(a / b)} for positive {@code b}. */
    static BigInteger ceilDiv(BigInteger a, BigInteger b) {
        BigInteger[] parts = a.divideAndRemainder(b);
        return parts[1].signum() > 0 ? parts[0].add(BigInteger.ONE) : parts[0];
    }
}
