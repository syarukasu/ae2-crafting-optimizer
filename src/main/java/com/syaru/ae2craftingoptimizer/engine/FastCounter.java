package com.syaru.ae2craftingoptimizer.engine;

import java.math.BigInteger;

/** Exact signed arithmetic with a primitive accumulator until the first overflow. */
public final class FastCounter {
    private long small;
    private BigInteger big;

    public void add(long amount) {
        if (big != null) {
            big = big.add(BigInteger.valueOf(amount));
            return;
        }
        long result = small + amount;
        if (((small ^ result) & (amount ^ result)) < 0) {
            big = BigInteger.valueOf(small).add(BigInteger.valueOf(amount));
        } else {
            small = result;
        }
    }

    public void add(BigInteger amount) {
        if (big == null && amount.bitLength() <= Long.SIZE - 1) {
            add(amount.longValue());
        } else {
            big = value().add(amount);
        }
    }

    public void add(FastCounter other) {
        if (other.big == null) {
            add(other.small);
        } else {
            big = value().add(other.big);
        }
    }

    public void subtract(long amount) {
        if (big != null) {
            big = big.subtract(BigInteger.valueOf(amount));
            return;
        }
        long result = small - amount;
        if (((small ^ amount) & (small ^ result)) < 0) {
            big = BigInteger.valueOf(small).subtract(BigInteger.valueOf(amount));
        } else {
            small = result;
        }
    }

    public void subtract(BigInteger amount) {
        if (big == null && amount.bitLength() <= Long.SIZE - 1) {
            subtract(amount.longValue());
        } else {
            big = value().subtract(amount);
        }
    }

    public void multiply(long factor) {
        if (big != null) {
            big = big.multiply(BigInteger.valueOf(factor));
            return;
        }
        long result = small * factor;
        if (Math.multiplyHigh(small, factor) != result >> (Long.SIZE - 1)) {
            big = BigInteger.valueOf(small).multiply(BigInteger.valueOf(factor));
        } else {
            small = result;
        }
    }

    public BigInteger value() {
        return big == null ? BigInteger.valueOf(small) : big;
    }
}
