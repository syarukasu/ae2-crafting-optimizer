package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.Map;

/**
 * The rows of an ExtendedAE Plus 1.6.4 {@code InfinityDataStorage}, given as its two maps: {@code longs} (its
 * {@code longAmounts}, rows of up to 63 bits) and {@code bigs} (its {@code bigAmounts}, the larger ones). The cell
 * keeps a key in at most one of them; each answer here also holds when a key is in both. Only rows above 0 count, as
 * in the cell's listing and extraction. No ExtendedAE Plus type is named here: the 1.6.4 mixin passes the maps.
 */
public final class InfinityData {
    private InfinityData() {
    }

    /** Exactly {@code extract(key, 1, SIMULATE) > 0} of the cell. */
    public static boolean holds(Object2LongMap<AEKey> longs, Object2ObjectMap<AEKey, BigInteger> bigs, AEKey key) {
        return longs.getLong(key) > 0L || positive(bigs.get(key));
    }

    /** The row of {@code key} as the cell's listing into an empty counter leaves it. */
    public static long listed(Object2LongMap<AEKey> longs, Object2ObjectMap<AEKey, BigInteger> bigs, AEKey key) {
        return listInto(0L, longs, bigs, key);
    }

    /** What the cell's {@code getAvailableStacks} leaves for {@code key} that held {@code existing}: long, then big. */
    public static long listInto(long existing, Object2LongMap<AEKey> longs, Object2ObjectMap<AEKey, BigInteger> bigs,
            AEKey key) {
        return InfinityRows.listBigInto(InfinityRows.listInto(existing, longs.getLong(key)), bigs.get(key));
    }

    /** The stored amount of {@code key}, {@link BigInteger#ZERO} when it holds none. */
    public static BigInteger exact(Object2LongMap<AEKey> longs, Object2ObjectMap<AEKey, BigInteger> bigs, AEKey key) {
        long row = longs.getLong(key);
        BigInteger big = bigs.get(key);
        if (!positive(big)) {
            return row > 0L ? BigInteger.valueOf(row) : BigInteger.ZERO;
        }
        return row > 0L ? big.add(BigInteger.valueOf(row)) : big;
    }

    /** Every row above 0, as a copy in one map. */
    public static Map<AEKey, BigInteger> rows(Object2LongMap<AEKey> longs, Object2ObjectMap<AEKey, BigInteger> bigs) {
        Object2ObjectOpenHashMap<AEKey, BigInteger> rows = new Object2ObjectOpenHashMap<>(longs.size() + bigs.size());
        for (Object2LongMap.Entry<AEKey> row : Object2LongMaps.fastIterable(longs)) {
            if (row.getLongValue() > 0L) {
                rows.put(row.getKey(), BigInteger.valueOf(row.getLongValue()));
            }
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> row : Object2ObjectMaps.fastIterable(bigs)) {
            if (positive(row.getValue())) {
                rows.merge(row.getKey(), row.getValue(), BigInteger::add);
            }
        }
        return rows;
    }

    private static boolean positive(BigInteger amount) {
        return amount != null && amount.signum() > 0;
    }

    /**
     * Generation of the ExtendedAE Plus storage registry. The UUID to {@code InfinityDataStorage} table
     * changes only through {@code updateCell}, {@code removeCell}, (1.6.4) {@code getOrCreateCell} and a new manager;
     * each bumps this counter, so a storage cached by a cell stays valid exactly while the generation is unchanged.
     */
    public static final class Stores {
        /** A generation no cache ever saw. */
        public static final long UNSEEN = Long.MIN_VALUE;
        private static long generation;

        private Stores() {
        }

        public static long generation() {
            return generation;
        }

        public static void bump() {
            generation++;
        }
    }
}
