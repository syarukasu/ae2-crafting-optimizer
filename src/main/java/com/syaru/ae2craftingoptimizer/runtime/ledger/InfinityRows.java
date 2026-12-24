package com.syaru.ae2craftingoptimizer.runtime.ledger;

import java.math.BigInteger;

/**
 * The listing rules of ExtendedAE Plus infinity cells for one key, as their {@code getAvailableStacks} applies them:
 * 1.5.5 with one BigInteger row ({@link #listInto(long, BigInteger)}), 1.6.4 with a long row
 * ({@link #listInto(long, long)}) and then a BigInteger row ({@link #listBigInto}). Absent or non-positive is 0,
 * beyond 64 bits is {@code Long.MAX_VALUE}. Nothing here allocates.
 */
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
     * What an ExtendedAE Plus 1.5.5 infinity cell's {@code getAvailableStacks} leaves in the listing for one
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
        long sum = existing + amount.longValue();
        return sum < 0 || sum < existing ? Long.MAX_VALUE : sum;
    }

    /** Whether {@code amount} exceeds {@code Long.MAX_VALUE}. */
    private static boolean beyondLong(BigInteger amount) {
        return amount.signum() > 0 && amount.bitLength() >= 64;
    }

    /**
     * What an ExtendedAE Plus 1.6.4 cell leaves for a key that held {@code existing}, from its {@code longAmounts} row
     * {@code amount} (0 when absent): a row of 0 or less is skipped, a sum beyond {@code Long.MAX_VALUE} (or a listing
     * already there) sets {@code Long.MAX_VALUE}, and otherwise the row is added.
     */
    public static long listInto(long existing, long amount) {
        if (amount <= 0L) {
            return existing;
        }
        return existing > Long.MAX_VALUE - amount ? Long.MAX_VALUE : existing + amount;
    }

    /**
     * What an ExtendedAE Plus 1.6.4 cell leaves for a key that held {@code existing}, from its {@code bigAmounts} row
     * {@code amount} (null when absent): a row of 0 or less is skipped, a listing of 0 or more becomes
     * {@code Long.MAX_VALUE}, and a negative one the exact sum clamped to {@code Long.MAX_VALUE}.
     */
    public static long listBigInto(long existing, BigInteger amount) {
        if (amount == null || amount.signum() <= 0) {
            return existing;
        }
        return existing >= 0L ? Long.MAX_VALUE : clampedSum(existing, amount);
    }

    /**
     * {@code min(existing + amount, Long.MAX_VALUE)} for a negative {@code existing} and a positive {@code amount},
     * without a BigInteger: a 64-bit row's low word added to {@code existing} wraps to the exact sum when it fits.
     */
    private static long clampedSum(long existing, BigInteger amount) {
        int bits = amount.bitLength();
        if (bits > Long.SIZE) {
            return Long.MAX_VALUE;
        }
        long sum = existing + amount.longValue();
        return bits == Long.SIZE && sum < 0L ? Long.MAX_VALUE : sum;
    }
}
