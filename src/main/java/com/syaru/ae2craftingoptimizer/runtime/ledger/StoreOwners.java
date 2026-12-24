package com.syaru.ae2craftingoptimizer.runtime.ledger;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

/**
 * Which cell binding owns each backing store ({@link CellBinding}): only the owner trusts its cell's journal, every
 * other binding of the same store lists its mount in full. An owner stays one while its ledger brings it up to date;
 * one its ledger has not reached since the tick before has lost its grid (AE2 merges a grid into another or drops it
 * when its last node leaves, and never updates that grid again), so the next binding of the store takes it over at
 * once and lists it from its own journal, not in full for the rest of the session. Owners gone that long are dropped
 * as the table grows, and every one when the server stops. Server thread only.
 */
public final class StoreOwners {
    private static final int FIRST_SWEEP = 256;
    private static final long SWEEP_AGE = 1200;
    private static final Reference2ObjectOpenHashMap<Object, CellBinding> OWNERS = new Reference2ObjectOpenHashMap<>();
    private static int sweepAt = FIRST_SWEEP;

    private StoreOwners() {
    }

    /** Whether {@code binding} owns {@code store}. */
    static boolean owns(Object store, CellBinding binding) {
        return store != null && OWNERS.get(store) == binding;
    }

    /**
     * Makes {@code binding}, brought up to date at server tick {@code tick}, the owner of {@code store} when the store
     * has none or its owner was not brought up to date since the tick before; whether {@code binding} owns it now.
     */
    static boolean take(Object store, CellBinding binding, long tick) {
        if (store == null) {
            return false;
        }
        CellBinding owner = OWNERS.get(store);
        if (owner != null && owner != binding && owner.seenAt() >= tick - 1) {
            return false;
        }
        OWNERS.put(store, binding);
        if (OWNERS.size() > sweepAt) {
            sweep(tick);
        }
        return true;
    }

    /** {@code binding} lets {@code store} go, if it owns it. */
    static void release(Object store, CellBinding binding) {
        if (owns(store, binding)) {
            OWNERS.remove(store);
        }
    }

    /** Drops the owners not brought up to date for {@link #SWEEP_AGE} ticks; the next sweep waits for twice as many. */
    private static void sweep(long tick) {
        var entries = OWNERS.reference2ObjectEntrySet().fastIterator();
        while (entries.hasNext()) {
            if (entries.next().getValue().seenAt() < tick - SWEEP_AGE) {
                entries.remove();
            }
        }
        sweepAt = Math.max(FIRST_SWEEP, OWNERS.size() * 2);
    }

    /** The server stopped: no store is owned any longer (its cells, drives and levels are let go). */
    public static void clear() {
        OWNERS.clear();
        sweepAt = FIRST_SWEEP;
    }
}
