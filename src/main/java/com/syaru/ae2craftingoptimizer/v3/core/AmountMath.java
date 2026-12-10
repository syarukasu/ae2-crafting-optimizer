package com.syaru.ae2craftingoptimizer.v3.core;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Exact bounded arithmetic utilities for ACO v3 up to {@code 10^1024}.
 *
 * <p>Provides zero-allocation fast checks for {@code long} ranges and safe
 * {@link BigInteger} boundary enforcement, clamping, and compact byte encoding.
 */
public final class AmountMath {

    /** Decimal exponent upper bound supported across planning, storage, and execution. */
    public static final int MAX_DECIMAL_EXPONENT = 1024;

    /** Absolute upper bound for any single quantity or execution count: {@code 10^1024}. */
    public static final BigInteger MAX_AMOUNT = BigInteger.TEN.pow(MAX_DECIMAL_EXPONENT);

    /** {@link Long#MAX_VALUE} cached as a {@link BigInteger}. */
    public static final BigInteger MAX_LONG_BIG = BigInteger.valueOf(Long.MAX_VALUE);

    /** Maximum encoded byte length for {@link #MAX_AMOUNT} (unsigned big-endian + sign byte). */
    public static final int MAX_ENCODED_BYTES = MAX_AMOUNT.toByteArray().length;

    private AmountMath() {
    }

    /**
     * Validates that {@code value} is non-null, non-negative, and at most {@link #MAX_AMOUNT}.
     *
     * @param value the value to validate
     * @param label diagnostic field label
     * @return the validated value
     */
    public static BigInteger requireNonNegativeWithinLimit(
            final BigInteger value,
            final String label) {
        Objects.requireNonNull(value, label);
        if (value.signum() < 0) {
            throw new IllegalArgumentException(label + " must be non-negative: " + value);
        }
        if (value.compareTo(MAX_AMOUNT) > 0) {
            throw new ArithmeticException(label + " exceeds 10^1024 limit");
        }
        return value;
    }

    /**
     * Validates that {@code value} is strictly positive and at most {@link #MAX_AMOUNT}.
     *
     * @param value the value to validate
     * @param label diagnostic field label
     * @return the validated value
     */
    public static BigInteger requirePositiveWithinLimit(
            final BigInteger value,
            final String label) {
        requireNonNegativeWithinLimit(value, label);
        if (value.signum() == 0) {
            throw new IllegalArgumentException(label + " must be positive");
        }
        return value;
    }

    /**
     * Adds two non-negative {@link BigInteger} values, enforcing the {@code 10^1024} ceiling.
     *
     * @param left left addend
     * @param right right addend
     * @return exact sum, or throws {@link ArithmeticException} if it exceeds {@link #MAX_AMOUNT}
     */
    public static BigInteger addExactWithinLimit(final BigInteger left, final BigInteger right) {
        final BigInteger sum = left.add(right);
        if (sum.compareTo(MAX_AMOUNT) > 0) {
            throw new ArithmeticException("Sum exceeds 10^1024 limit");
        }
        return sum;
    }

    /**
     * Adds two non-negative {@link BigInteger} values and saturates at {@link #MAX_AMOUNT}.
     *
     * @param left left addend
     * @param right right addend
     * @return saturated sum in {@code [0, MAX_AMOUNT]}
     */
    public static BigInteger addSaturated(final BigInteger left, final BigInteger right) {
        final BigInteger sum = left.add(right);
        return sum.compareTo(MAX_AMOUNT) > 0 ? MAX_AMOUNT : sum;
    }

    /**
     * Multiplies two non-negative {@link BigInteger} values, enforcing the {@code 10^1024} ceiling.
     *
     * @param left multiplicand
     * @param right multiplier
     * @return exact product within {@link #MAX_AMOUNT}
     */
    public static BigInteger multiplyExactWithinLimit(
            final BigInteger left,
            final BigInteger right) {
        if (left.signum() == 0 || right.signum() == 0) {
            return BigInteger.ZERO;
        }
        // Quick bit-length upper guard before allocating huge temporary products
        if (left.bitLength() + right.bitLength() - 1 > MAX_AMOUNT.bitLength() + 1) {
            throw new ArithmeticException("Product exceeds 10^1024 limit");
        }
        final BigInteger product = left.multiply(right);
        if (product.compareTo(MAX_AMOUNT) > 0) {
            throw new ArithmeticException("Product exceeds 10^1024 limit");
        }
        return product;
    }

    /**
     * Computes {@code ceil(numerator / denominator)} for non-negative numerator and positive divisor.
     *
     * @param numerator required total output
     * @param denominator output produced per single craft execution
     * @return exact execution count within {@link #MAX_AMOUNT}
     */
    public static BigInteger ceilDiv(final BigInteger numerator, final long denominator) {
        if (denominator <= 0L) {
            throw new IllegalArgumentException("denominator must be positive: " + denominator);
        }
        if (numerator.signum() <= 0) {
            return BigInteger.ZERO;
        }
        if (denominator == 1L) {
            return requireNonNegativeWithinLimit(numerator, "ceilDiv");
        }
        final BigInteger denomBig = BigInteger.valueOf(denominator);
        final BigInteger[] qr = numerator.divideAndRemainder(denomBig);
        final BigInteger result = qr[1].signum() == 0 ? qr[0] : qr[0].add(BigInteger.ONE);
        return requireNonNegativeWithinLimit(result, "ceilDiv");
    }

    /**
     * Clamps a non-negative {@link BigInteger} into {@code [0, Long.MAX_VALUE]}.
     *
     * @param value non-negative value
     * @return clamped {@code long}
     */
    public static long clampToLong(final BigInteger value) {
        if (value == null || value.signum() <= 0) {
            return 0L;
        }
        return value.compareTo(MAX_LONG_BIG) >= 0 ? Long.MAX_VALUE : value.longValue();
    }

    /**
     * The exact {@code left * right} of non-negative factors while it fits a long, else -1: the long
     * fast path of a hot loop, which takes the BigInteger path only at the overflow boundary.
     */
    public static long exactOrNegative(final long left, final long right) {
        final long product = left * right;
        return Math.multiplyHigh(left, right) == 0L && product >= 0L ? product : -1L;
    }

    /**
     * Returns {@code left * right} for non-negative inputs, or {@link Long#MAX_VALUE} on overflow.
     *
     * @param left non-negative factor
     * @param right non-negative factor
     * @return saturated product
     */
    public static long saturatingMultiply(final long left, final long right) {
        final long high = Math.multiplyHigh(left, right);
        final long low = left * right;
        return high == 0L && low >= 0L ? low : Long.MAX_VALUE;
    }

    /**
     * Returns {@code min(bigValue, longCap)} for non-negative inputs without overflowing {@code long}.
     *
     * @param bigValue non-negative BigInteger bound (up to {@code 10^1024})
     * @param longCap non-negative long bound
     * @return exact minimum as a {@code long}
     */
    public static long minBigAndLong(final BigInteger bigValue, final long longCap) {
        if (longCap <= 0L || bigValue == null || bigValue.signum() <= 0) {
            return 0L;
        }
        if (bigValue.bitLength() > 63) {
            return longCap;
        }
        final long small = bigValue.longValue();
        return Math.min(small, longCap);
    }

    /**
     * Computes {@code min(floor(stock / perExec), currentCap)} safely for huge {@code stock}.
     *
     * @param stock available stock (may exceed {@code Long.MAX_VALUE})
     * @param perExec positive input required per single execution
     * @param currentCap current upper cap for batch multiplier {@code K}
     * @return bounded batch multiplier in {@code [0, currentCap]}
     */
    public static long boundByBigStock(
            final BigInteger stock,
            final long perExec,
            final long currentCap) {
        if (currentCap <= 0L || perExec <= 0L || stock == null || stock.signum() <= 0) {
            return 0L;
        }
        // If stock already exceeds perExec * currentCap, currentCap is the tighter bound.
        final BigInteger neededForCap = BigInteger.valueOf(perExec)
                .multiply(BigInteger.valueOf(currentCap));
        if (stock.compareTo(neededForCap) >= 0) {
            return currentCap;
        }
        return stock.divide(BigInteger.valueOf(perExec)).longValue();
    }

    /**
     * Encodes a positive {@link BigInteger} within {@link #MAX_AMOUNT} into compact big-endian bytes.
     *
     * @param value positive value within limit
     * @return encoded byte array suitable for NBT {@code ByteArrayTag}
     */
    public static byte[] encodeBig(final BigInteger value) {
        requireNonNegativeWithinLimit(value, "encodeBig");
        return value.toByteArray();
    }

    /**
     * Decodes a byte array created by {@link #encodeBig(BigInteger)} with strict length/range checks.
     *
     * @param bytes raw NBT bytes
     * @return decoded non-negative {@link BigInteger} within {@link #MAX_AMOUNT}
     */
    public static BigInteger decodeBig(final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0 || bytes.length > MAX_ENCODED_BYTES) {
            throw new IllegalArgumentException("Invalid BigInteger byte length: " + bytes.length);
        }
        final BigInteger value = new BigInteger(bytes);
        return requireNonNegativeWithinLimit(value, "decodeBig");
    }
}
