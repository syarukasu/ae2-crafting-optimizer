package com.syaru.ae2craftingoptimizer.runtime;

import java.math.BigInteger;

/** The listing rule for BigInteger rows: absent or non-positive is 0, beyond 64 bits is Long.MAX_VALUE. */
public final class InfinityRows {
    private InfinityRows() {
    }

    public static long clamp(BigInteger amount) {
        if (amount == null || amount.signum() <= 0) {
            return 0L;
        }
        return amount.bitLength() < 64 ? amount.longValue() : Long.MAX_VALUE;
    }

    /**
     * What an ExtendedAE Plus 1.6.4 infinity cell's {@code getAvailableStacks} leaves in the listing for one
     * key whose amount there was {@code existing} before the cell listed, the cell's row being {@code amount}
     * (null when absent): a row beyond 64 bits or a sum that overflows sets {@code Long.MAX_VALUE}, a listing
     * already at {@code Long.MAX_VALUE} stays there, and otherwise the row is added.
     */
    public static long listInto(long existing, BigInteger amount) {
        if (amount == null) {
            return existing;
        }
        if (beyondLong(amount) || existing == Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return listInto(existing, amount.longValue());
    }

    /** Whether {@code amount} exceeds {@code Long.MAX_VALUE}. */
    private static boolean beyondLong(BigInteger amount) {
        return amount.signum() > 0 && amount.bitLength() >= 64;
    }

    /**
     * {@link #listInto(long, BigInteger)} for a positive row of up to 63 bits.
     */
    public static long listInto(final long existing, final long amount) {
        if (existing == Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        final long sum = existing + amount;
        return sum < 0 || sum < existing ? Long.MAX_VALUE : sum;
    }
}
