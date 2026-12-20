package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** Fixture access to the exact byte counts' nearest double ({@link BigBytes#nearestDouble}). */
public final class BytesProbe {
    private BytesProbe() {
    }

    /** The nearest double of {@code plain} bytes plus {@code numerator} over {@code perByte}. */
    public static double nearest(BigInteger plain, int perByte, BigInteger numerator) {
        BigBytes bytes = new BigBytes();
        bytes.addExactPlain(plain);
        bytes.addNumerator(perByte, numerator);
        return bytes.nearestDouble();
    }
}
