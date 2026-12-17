package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.InfinityCellView;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.math.BigInteger;

/**
 * The part of an infinity cell's rows beyond {@code Long.MAX_VALUE}, or of a storage subnet's exact sums
 * beyond 64 bits: listings clamp such rows, the ledger adds the excess as a BigInteger so that its totals
 * stay the exact network sum. Only keys beyond 64 bits ever have an entry; every other key costs one
 * empty-map check.
 */
final class ExcessRows {
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private final Object2ObjectOpenHashMap<AEKey, BigInteger> rows = new Object2ObjectOpenHashMap<>();

    /** {@code listed} is the clamped row of {@code key} now held for {@code cell} (null: not a cell). */
    void settle(AEKey key, long listed, TrackedCell cell, LedgerTotals totals) {
        withdrawOne(key, totals);
        if (listed == Long.MAX_VALUE && cell instanceof InfinityCellView view) {
            BigInteger exact = view.aco$exactAmount(key);
            if (exact.compareTo(LONG_MAX) > 0) {
                BigInteger extra = exact.subtract(LONG_MAX);
                rows.put(key, extra);
                totals.addBig(key, extra);
            }
        }
    }

    /**
     * {@code beyond} is the part of {@code key}'s row beyond its clamped 64-bit part, as another grid's ledger
     * holds it exactly ({@link SubnetFeed}); null or 0 when the row fits in 64 bits.
     */
    void settleExact(AEKey key, BigInteger beyond, LedgerTotals totals) {
        withdrawOne(key, totals);
        if (beyond != null && beyond.signum() != 0) {
            rows.put(key, beyond);
            totals.addBig(key, beyond);
        }
    }

    private void withdrawOne(AEKey key, LedgerTotals totals) {
        BigInteger old = rows.isEmpty() ? null : rows.remove(key);
        if (old != null) {
            totals.addBig(key, old.negate());
        }
    }

    /** After a full listing of {@code cell}: the saturated rows get their excess again. */
    void relisted(Object2LongMap<AEKey> listed, TrackedCell cell, LedgerTotals totals) {
        withdraw(totals);
        if (!(cell instanceof InfinityCellView)) {
            return;
        }
        for (Object2LongMap.Entry<AEKey> row : listed.object2LongEntrySet()) {
            if (row.getLongValue() == Long.MAX_VALUE) {
                settle(row.getKey(), Long.MAX_VALUE, cell, totals);
            }
        }
    }

    void withdraw(LedgerTotals totals) {
        if (rows.isEmpty()) {
            return;
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> row : rows.object2ObjectEntrySet()) {
            totals.addBig(row.getKey(), row.getValue().negate());
        }
        rows.clear();
    }
}
