package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.Arrays;

/** Observes the last order written to StorageService's private watcher comparison map. */
public final class StorageWatcherHistory {
    private final int previousSize;
    private AEKey[] keys;
    private long[] amounts;
    private int[] changedIndices;
    private long[] changedAmounts;
    private int size;

    public StorageWatcherHistory(int previousSize) {
        this.previousSize = previousSize;
        keys = new AEKey[Math.min(32, previousSize)];
        amounts = new long[keys.length];
    }

    public boolean record(AEKey key, long amount) {
        // clear() retains capacity. Keep only builds known to fit the previous table so a
        // rehash cannot have changed the order produced by inserting the same sequence.
        if (size == previousSize) return false;
        if (size == keys.length) {
            int length = Math.min(previousSize, keys.length + (keys.length >> 1));
            keys = Arrays.copyOf(keys, length);
            amounts = Arrays.copyOf(amounts, length);
        }
        keys[size] = key;
        amounts[size++] = amount;
        return true;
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

    public boolean updateAmounts(KeyCounter current, Object2LongMap<AEKey> previous) {
        if (previous.getClass() != Object2LongOpenHashMap.class || previous.size() != size) return false;
        int index = 0;
        int changes = 0;
        int maxChanges = Math.max(8, size >>> 3);
        for (var entry : current) {
            var key = entry.getKey();
            if (index == size || key != keys[index]) return false;
            // A tagged fluid's native map equality is content-based and its exposed tag can change.
            if (key instanceof AEFluidKey fluid && fluid.hasTag()) return false;
            long amount = entry.getLongValue();
            if (amount <= 0) return false;
            if (amount != amounts[index]) {
                // A dense replacement is cheaper as the original clear and copy.
                if (changes == maxChanges) return false;
                if (previous.getLong(key) != amounts[index]) return false;
                if (changedIndices == null) {
                    changedIndices = new int[16];
                    changedAmounts = new long[16];
                } else if (changes == changedIndices.length) {
                    int length = changes + (changes >> 1);
                    changedIndices = Arrays.copyOf(changedIndices, length);
                    changedAmounts = Arrays.copyOf(changedAmounts, length);
                }
                changedIndices[changes] = index;
                changedAmounts[changes++] = amount;
            }
            index++;
        }
        if (index != size) return false;
        // The original map was filled in this same key order. Updating existing slots leaves
        // the table layout and the following refresh's removal-notification order unchanged.
        for (int change = 0; change < changes; change++) {
            int slot = changedIndices[change];
            long amount = changedAmounts[change];
            previous.put(keys[slot], amount);
            amounts[slot] = amount;
        }
        return true;
    }
}
