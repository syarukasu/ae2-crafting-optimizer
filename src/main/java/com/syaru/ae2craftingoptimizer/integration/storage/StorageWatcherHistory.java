package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import java.util.Arrays;

/** Observes the last order written to StorageService's private watcher comparison map. */
public final class StorageWatcherHistory {
    private AEKey[] keys = new AEKey[32];
    private long[] amounts = new long[32];
    private int size;

    public void record(AEKey key, long amount) {
        if (size == keys.length) {
            int length = keys.length + (keys.length >> 1);
            keys = Arrays.copyOf(keys, length);
            amounts = Arrays.copyOf(amounts, length);
        }
        keys[size] = key;
        amounts[size++] = amount;
    }

    public boolean matches(KeyCounter current) {
        int index = 0;
        for (var entry : current) {
            if (index == size || amounts[index] != entry.getLongValue()) return false;
            if (entry.getKey() != keys[index]) return false;
            index++;
        }
        return index == size;
    }
}
