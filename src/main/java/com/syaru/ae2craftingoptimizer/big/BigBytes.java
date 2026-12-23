package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;

/**
 * Crafting storage bytes as an exact rational, numerators grouped by amount per byte.
 */
public final class BigBytes {
    /** The bits of an integer a double holds exactly. */
    private static final int DOUBLE_EXACT = 53;
    private final Int2ObjectOpenHashMap<BigInteger> stacks = new Int2ObjectOpenHashMap<>();
    private BigInteger plain = BigInteger.ZERO;

    /** Adds exact stack bytes (an aggregated numerator). */
    void addNumerator(int perByte, BigInteger numerator) {
        stacks.merge(perByte, numerator, BigInteger::add);
    }

    /** Adds exact plain bytes. */
    void addExactPlain(BigInteger bytes) {
        plain = plain.add(bytes);
    }

    /** The exact byte count, rounded up. */
    public BigInteger exact() {
        BigInteger[] value = rational();
        BigInteger[] parts = value[0].divideAndRemainder(value[1]);
        return parts[1].signum() > 0 ? parts[0].add(BigInteger.ONE) : parts[0];
    }

    /**
     * The exact byte count as the nearest double: the quotient of numerator and denominator divided once, not each
     * rounded to a double first (a numerator past a double's range would read as infinity, and past 2^53 would round
     * before the division). Beyond a double's range it is infinity, as AE2's own double sum of such bytes would be.
     */
    double nearestDouble() {
        BigInteger[] value = rational();
        if (value[0].bitLength() <= DOUBLE_EXACT && value[1].bitLength() <= DOUBLE_EXACT) {
            return value[0].doubleValue() / value[1].doubleValue();
        }
        return new BigDecimal(value[0]).divide(new BigDecimal(value[1]), MathContext.DECIMAL128).doubleValue();
    }

    /** The exact byte count as {numerator, denominator}. */
    BigInteger[] rational() {
        BigInteger common = BigInteger.ONE;
        for (int perByte : stacks.keySet()) {
            BigInteger value = BigInteger.valueOf(perByte);
            common = common.divide(common.gcd(value)).multiply(value);
        }
        BigInteger numerator = plain.multiply(common);
        for (Int2ObjectMap.Entry<BigInteger> entry : stacks.int2ObjectEntrySet()) {
            numerator = numerator.add(entry.getValue().multiply(common.divide(BigInteger.valueOf(entry.getIntKey()))));
        }
        return new BigInteger[] {numerator, common};
    }
}
