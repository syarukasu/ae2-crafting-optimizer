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
        if (table.isOverflow(id)) {
            return AmountMath.boundByBigStock(table.getBig(id), perExec, currentCap);
        }
        return Math.min(currentCap, table.getLongClamped(id) / perExec);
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
