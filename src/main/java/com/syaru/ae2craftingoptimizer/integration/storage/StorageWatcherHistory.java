package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.Arrays;
import java.util.function.Predicate;

/** Observes the last order written to StorageService's private watcher comparison map. */
public final class StorageWatcherHistory {
    private java.util.IdentityHashMap<AEKey, Object> identities;

    private static boolean isBaseKey(Object key) {
        if (key == null) return false;
        Class<?> type = key.getClass();
        return type == AEItemKey.class || type == AEFluidKey.class;
    }

    public static boolean knownEligible(AEKey key) {
        return key != null && (isBaseKey(key) || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() && com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey.matches(key));
    }

    boolean validated(AEKey key) {
        if (isBaseKey(key)) return true;
        if (!knownEligible(key)) return false;
        Object primary = key.getPrimaryKey();
        if (primary == null) return false;
        if (identities == null) identities = new java.util.IdentityHashMap<>();
        Object previous = identities.putIfAbsent(key, primary);
        // Never overwrite a changed primary: older history depends on it.
        return previous == null || previous == primary;
    }

    public boolean stillValid() {
        if (identities == null) return true;
        for (java.util.Map.Entry<AEKey, Object> entry : identities.entrySet()) {
            AEKey key = entry.getKey();
            if (!knownEligible(key) || key.getPrimaryKey() != entry.getValue()) return false;
        }
        return true;
    }

    public boolean hasMutableIdentities() { return identities != null; }

    private final int previousSize;
    private AEKey[] keys;
    private long[] amounts;
    private int[] changedIndices;
    private long[] changedAmounts;
    private int size;
    private boolean amountUpdatesSupported = true;

    public StorageWatcherHistory(int previousSize) {
        this.previousSize = previousSize;
        keys = new AEKey[Math.min(32, previousSize)];
        amounts = new long[keys.length];
    }

    public boolean record(AEKey key, long amount) {
        // clear() retains capacity. Keep only builds known to fit the previous table so a
        // rehash cannot have changed the order produced by inserting the same sequence.
        if (size == previousSize || !validated(key)) return false;
        if (size == keys.length) {
            int length = Math.min(previousSize, keys.length + (keys.length >> 1));
            keys = Arrays.copyOf(keys, length);
            amounts = Arrays.copyOf(amounts, length);
        }
        keys[size] = key;
        amounts[size++] = amount;
        // A tagged fluid's equality depends on contents of its publicly exposed tag.
        if (key instanceof AEFluidKey fluid && fluid.hasTag()) amountUpdatesSupported = false;
        return true;
    }

    public boolean supportsAmountUpdates() {
        return amountUpdatesSupported;
    }

    public java.util.List<StorageBusNetworkTotals.Amount> stageNativeAmounts(KeyCounter current, Object2LongMap<AEKey> previous) {
        int count = prepareAmounts(current, previous, key -> true);
        if (count < 0) return null;
        java.util.List<StorageBusNetworkTotals.Amount> changes = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            changes.add(new StorageBusNetworkTotals.Amount(changedKey(i), changedAmount(i), changedIndices[i]));
        }
        return changes;
    }

    public boolean matches(KeyCounter current) {
        if (!stillValid()) return false;
        int index = 0;
        for (var rows = FilteredStockMerge.orderedEntries(current); rows.hasNext();) {
            var entry = rows.next();
            if (index == size || amounts[index] != entry.getLongValue()) return false;
            if (entry.getKey() != keys[index]) return false;
            index++;
        }
        return index == size && stillValid();
    }

    public boolean updateAmounts(KeyCounter current, Object2LongMap<AEKey> previous, boolean allowDense) {
        // Native notification callbacks have finished. Reuse the table even if many amounts changed,
        // provided its key identities, ordering and previous amounts still match.
        int changes = allowDense ? prepareAmounts(current, previous, key -> true, size)
                : prepareAmounts(current, previous, key -> true);
        if (changes < 0) return false;
        commitAmounts(previous, changes);
        return true;
    }

    /**
     * Proves that the complete native listing has the same identities and order, then stages the
     * changed values. A rejected row never changes the live comparison map.
     */
    public int prepareAmounts(KeyCounter current, Object2LongMap<AEKey> previous,
            Predicate<AEKey> canStage) {
        return prepareAmounts(current, previous, canStage, Math.max(8, size >>> 3));
    }

    private int prepareAmounts(KeyCounter current, Object2LongMap<AEKey> previous,
            Predicate<AEKey> canStage, int maxChanges) {
        if (!stillValid() || !amountUpdatesSupported || previous.getClass() != Object2LongOpenHashMap.class
                || previous.size() != size) return -1;
        int index = 0;
        int changes = 0;
        for (var rows = FilteredStockMerge.orderedEntries(current); rows.hasNext();) {
            var entry = rows.next();
            var key = entry.getKey();
            if (index == size || key != keys[index]) return -1;
            long amount = entry.getLongValue();
            if (amount <= 0) return -1;
            if (amount != amounts[index]) {
                if (changes == maxChanges || previous.getLong(key) != amounts[index] || !canStage.test(key)) {
                    return -1;
                }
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
        return index == size && stillValid() ? changes : -1;
    }

    public AEKey changedKey(int index) {
        return keys[changedIndices[index]];
    }

    public long changedAmount(int index) {
        return changedAmounts[index];
    }

    public void commitAmounts(Object2LongMap<AEKey> previous, int changes) {
        // The original map was filled in this same key order. Updating existing slots leaves
        // the table layout and the following refresh's removal-notification order unchanged.
        for (int change = 0; change < changes; change++) {
            int slot = changedIndices[change];
            long amount = changedAmounts[change];
            previous.put(keys[slot], amount);
            amounts[slot] = amount;
        }
    }
}
