package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import it.unimi.dsi.fastutil.objects.Object2LongMap;

/** A grid's cached inventory ({@code cachedAvailableStacks} and {@code cachedAvailableAmounts}), as the ledger writes it. */
final class CachedInventory {
    private CachedInventory() {
    }

    /** Writes {@code value} of {@code key} into the cached inventory; whether it changed. */
    static boolean write(LedgerHost host, AEKey key, long value) {
        Object2LongMap<AEKey> previous = host.aco$cachedAmounts();
        long old = value == 0L ? previous.removeLong(key) : previous.put(key, value);
        if (old == value) {
            return false;
        }
        try {
            updateStack(host.aco$cachedStacks(), key, value);
        } catch (RuntimeException | Error failure) {
            if (old == 0L) {
                previous.removeLong(key);
            } else {
                previous.put(key, old);
            }
            throw failure;
        }
        return true;
    }

    private static void updateStack(KeyCounter stacks, AEKey key, long value) {
        if (value == 0) {
            stacks.remove(key);
        } else {
            stacks.set(key, value);
        }
    }
}
