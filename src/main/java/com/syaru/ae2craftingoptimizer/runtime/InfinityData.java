package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.util.storage.InfinityDataStorage;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import java.math.BigInteger;
import java.util.Map;

/**
 * The rows of an ExtendedAE Plus 1.6.4 {@code InfinityDataStorage}: the positive rows of up to 63 bits in
 * {@code longAmounts}, the larger ones in {@code bigAmounts}. A key is in at most one of the two maps.
 */
public final class InfinityData {
    private InfinityData() {
    }

    /**
     * Exactly {@code extract(key, 1, SIMULATE) > 0} of the cell that holds {@code data} (null: no storage).
     */
    public static boolean holds(final InfinityDataStorage data, final AEKey key) {
        return data != null && (data.longAmounts.getLong(key) > 0 || positive(data.bigAmounts.get(key)));
    }

    private static boolean positive(final BigInteger amount) {
        return amount != null && amount.signum() > 0;
    }

    /**
     * The row of {@code key} as the cell's listing clamps it to 64 bits.
     */
    public static long listed(final InfinityDataStorage data, final AEKey key) {
        if (data == null) {
            return 0L;
        }
        final long row = data.longAmounts.getLong(key);
        return row > 0 ? row : positive(data.bigAmounts.get(key)) ? Long.MAX_VALUE : 0L;
    }

    /**
     * What the cell's {@code getAvailableStacks} leaves for {@code key}; see {@link InfinityRows#listInto}.
     */
    public static long listInto(final long existing, final InfinityDataStorage data, final AEKey key) {
        if (data == null) {
            return existing;
        }
        final long row = data.longAmounts.getLong(key);
        if (row > 0) {
            return InfinityRows.listInto(existing, row);
        }
        return positive(data.bigAmounts.get(key)) ? Long.MAX_VALUE : existing;
    }

    /**
     * The stored amount of {@code key}, {@link BigInteger#ZERO} when absent.
     */
    public static BigInteger exact(final InfinityDataStorage data, final AEKey key) {
        if (data == null) {
            return BigInteger.ZERO;
        }
        final long row = data.longAmounts.getLong(key);
        if (row > 0) {
            return BigInteger.valueOf(row);
        }
        final BigInteger big = data.bigAmounts.get(key);
        return positive(big) ? big : BigInteger.ZERO;
    }

    /**
     * Every row, as a copy in one map.
     */
    public static Map<AEKey, BigInteger> rows(final InfinityDataStorage data) {
        if (data == null) {
            return Map.of();
        }
        final Object2ObjectOpenHashMap<AEKey, BigInteger> rows =
                new Object2ObjectOpenHashMap<>(data.longAmounts.size() + data.bigAmounts.size());
        for (final Object2LongMap.Entry<AEKey> row : data.longAmounts.object2LongEntrySet()) {
            rows.put(row.getKey(), BigInteger.valueOf(row.getLongValue()));
        }
        rows.putAll(data.bigAmounts);
        return rows;
    }
}
