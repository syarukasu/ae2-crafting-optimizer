package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;

/**
 * Crafting storage bytes, kept twice: as AE2's {@code double} sum in AE2's order (equal to AE2 while
 * every amount fits a long) and as an exact rational, numerators grouped by amount per byte.
 */
public final class BigBytes {
    private static final BigInteger EIGHT = BigInteger.valueOf(8);
    /** The bits of an integer a double holds exactly. */
    private static final int DOUBLE_EXACT = 53;
    private final Int2ObjectOpenHashMap<BigInteger> stacks = new Int2ObjectOpenHashMap<>();
    private BigInteger plain = BigInteger.ZERO;
    private double ae;

    /** {@code addStackBytes}: amount times multiplier, eight bytes per amount-per-byte. */
    void addStack(AEKey key, BigInteger amount, BigInteger multiplier) {
        int perByte = key.getType().getAmountPerByte();
        ae += amount.doubleValue() * multiplier.doubleValue() / perByte * 8;
        BigInteger numerator = amount.multiply(multiplier).multiply(EIGHT);
        stacks.merge(perByte, numerator, BigInteger::add);
    }

    /** {@code addBytes(long)}. */
    void addPlain(BigInteger bytes) {
        ae += bytes.doubleValue();
        plain = plain.add(bytes);
    }

    /** {@code parent.addBytes(child.bytes)}. */
    void addAll(BigBytes child) {
        ae += child.ae;
        plain = plain.add(child.plain);
        for (Int2ObjectMap.Entry<BigInteger> entry : child.stacks.int2ObjectEntrySet()) {
            stacks.merge(entry.getIntKey(), entry.getValue(), BigInteger::add);
        }
    }

    /** {@code (long) Math.ceil(bytes)} as AE2 computes it. */
    public long ae2() {
        return (long) Math.ceil(ae);
    }

    /** Adds exact stack bytes (an aggregated numerator) without touching AE2's double sum. */
    void addNumerator(int perByte, BigInteger numerator) {
        stacks.merge(perByte, numerator, BigInteger::add);
    }

    /** Adds exact plain bytes without touching AE2's double sum. */
    void addExactPlain(BigInteger bytes) {
        plain = plain.add(bytes);
    }

    /** Adds to AE2's double sum alone (a total whose every partial sum is exact in a double). */
    void addAe(double bytes) {
        ae += bytes;
    }

    /** AE2's double sum so far. */
    double ae() {
        return ae;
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
