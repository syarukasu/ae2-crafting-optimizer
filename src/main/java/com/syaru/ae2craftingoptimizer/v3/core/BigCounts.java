package com.syaru.ae2craftingoptimizer.v3.core;

import java.math.BigInteger;

/** Batch bounds and NBT persistence over a {@link BigCountTable}. */
public final class BigCounts {
    private BigCounts() {
    }

    /** The largest {@code K <= currentCap} with {@code K * perExec <= count(id)}. */
    public static long boundBatchMultiplier(final BigCountTable table, final int id, final long perExec,
            final long currentCap) {
        if (currentCap <= 0L || perExec <= 0L) {
            return 0L;
        }
        long held = table.getLongClamped(id);
        if (perExec == 1L) {
            return Math.min(currentCap, held);
        }
        long bound = held / perExec;
        if (bound < currentCap && table.isOverflow(id)) {
            return AmountMath.boundByBigStock(table.getBig(id), perExec, currentCap);
        }
        return Math.min(currentCap, bound);
    }

    /** Applies a signed delta: positive adds, negative subtracts clamped at zero; returns the magnitude applied. */
    public static long applySigned(final BigCountTable table, final int id, final long signedDelta) {
        if (signedDelta >= 0L) {
            table.addLong(id, signedDelta);
            return signedDelta;
        }
        if (signedDelta == Long.MIN_VALUE) {
            return AmountMath.clampToLong(table.subtractUpToBig(id, AmountMath.MAX_LONG_BIG.add(BigInteger.ONE)));
        }
        return table.subtractUpToLong(id, -signedDelta);
    }

    /** NBT form of an overflowing slot; empty when the slot fits a {@code long} (persist the long then). */
    public static byte[] encodeOverflowBytes(final BigCountTable table, final int id) {
        return table.isOverflow(id) ? AmountMath.encodeBig(table.getBig(id)) : new byte[0];
    }

    /** Restores a slot from its persisted {@code long} value or, when non-empty, its overflow bytes. */
    public static void restoreSlot(final BigCountTable table, final int id, final long persistedSmall,
            final byte[] overflowBytes) {
        if (overflowBytes.length > 0) {
            table.setExact(id, AmountMath.decodeBig(overflowBytes));
            return;
        }
        if (persistedSmall < 0L) {
            throw new IllegalArgumentException("Negative persisted count: " + persistedSmall);
        }
        table.setExact(id, BigInteger.valueOf(persistedSmall));
    }
}
