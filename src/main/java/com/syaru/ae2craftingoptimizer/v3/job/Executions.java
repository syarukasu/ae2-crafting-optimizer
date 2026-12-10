package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;

/**
 * A task's remaining executions, exact up to {@code 10^1024}: a {@code long} while the count fits one
 * (every push then decrements without allocating), a {@link BigInteger} only above {@link Long#MAX_VALUE},
 * moving back to the long once the count fits again.
 */
final class Executions {
    private long small;
    private BigInteger big;

    Executions(final BigInteger count) {
        set(count);
    }

    private void set(final BigInteger count) {
        if (count.compareTo(AmountMath.MAX_LONG_BIG) <= 0) {
            this.small = count.longValue();
            this.big = null;
        } else {
            this.small = Long.MAX_VALUE;
            this.big = count;
        }
    }

    BigInteger exact() {
        return this.big != null ? this.big : BigInteger.valueOf(this.small);
    }

    /** The count, or {@link Long#MAX_VALUE} beyond a long; never allocates. */
    long clamped() {
        return this.small;
    }

    boolean isZero() {
        return this.big == null && this.small == 0L;
    }

    /** Takes {@code count} (positive) away, never below zero. */
    void subtract(final long count) {
        if (this.big == null) {
            this.small = Math.max(0L, this.small - count);
        } else {
            set(this.big.subtract(BigInteger.valueOf(count)).max(BigInteger.ZERO));
        }
    }
}
