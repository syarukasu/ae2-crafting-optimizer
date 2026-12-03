package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;

/**
 * Keeps an owned subtree's private listing at the filtered bus. An unknown
 * leaf or a change to key membership/order uses the delegate's listing.
 */
public final class StorageBusListing {
    public interface PreciseProjection {
        boolean aco$tryPreciseBusListing(KeyCounter source, KeyCounter destination);
    }

    private static final class NativeFilter {
        private static final Field STOCK = stockField();

        private static Field stockField() {
            String name = PrecisePriorityList.class.getName();
            if (!StorageWatcherSparseProof.matches(PrecisePriorityList.class.getClassLoader(), Map.of(
                    name, "2565c2f2baa8c1021e348d3aae9656d19a934d16e50ed94ccdac4b290a4988ea"))
                    || !ScopedTransformOwners.matchesPhysical(name, Set.of(), Set.of())) return null;
            try {
                var field = PrecisePriorityList.class.getDeclaredField("list");
                return field.getType() == KeyCounter.class && field.trySetAccessible() ? field : null;
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }
    }
    private MEStorage delegate;
    private KeyCounter listing;
    private StorageBusNetworkTotals totals;
    private int retry;

    public boolean trySinglePrecise(KeyCounter source, KeyCounter destination, PrecisePriorityList partition) {
        if (source == destination || source != listing || totals == null || !totals.hasPlainPreciseRows(source)) {
            return false;
        }
        AEKey filterKey = singlePositiveFilterKey(partition);
        if (filterKey == null) return false;
        var stored = totals.preciseRepresentative(filterKey);
        if (stored == null) return true;
        var transfer = StorageBusRowTransfer.forTarget(destination);
        // The one possible write must be callback-free. A refusal leaves the native loop untouched.
        return transfer != null && transfer.tryTransferFresh(stored, source.get(stored));
    }

    private static AEKey singlePositiveFilterKey(PrecisePriorityList partition) {
        var field = NativeFilter.STOCK;
        if (field == null || partition.getClass() != PrecisePriorityList.class) return null;
        try {
            var counter = (KeyCounter) field.get(partition);
            if (counter.getClass() != KeyCounter.class || !((Object) counter instanceof FilteredStockMerge.Counter owner))
                return null;
            var groups = owner.aco$storageGroups();
            if (groups.size() != 1 || !(groups.values().iterator().next() instanceof FilteredStockMerge.Group group)
                    || !(group.aco$plainListingRecords() instanceof Object2LongOpenHashMap<?> records)
                    || !records.getClass().getName().equals("appeng.api.stacks.AEKey2LongMap$OpenHashMap")
                    || records.getClass().getSuperclass() != Object2LongOpenHashMap.class
                    || records.defaultReturnValue() != 0 || records.size() != 1) return null;
            var entry = records.object2LongEntrySet().iterator().next();
            return entry.getLongValue() > 0 && entry.getKey() instanceof AEKey key
                    && StorageBusNetworkTotals.plainPreciseKey(key) ? key : null;
        } catch (IllegalAccessException | RuntimeException unavailable) {
            return null;
        }
    }

    public KeyCounter read(MEStorage current) {
        if (!NativeStockCounterAccess.hasPinnedOpenHashTable() || !FilteredStockMerge.nativeOwners()) {
            return current.getAvailableStacks();
        }
        if (current != delegate) {
            delegate = current;
            listing = null;
            totals = null;
            retry = 0;
        }
        if (retry > 0) {
            retry--;
            return current.getAvailableStacks();
        }

        var observed = InfinityStorageReadSet.observeMixed(current);
        if (observed != null && totals != null && totals.advanceBusListing(observed, listing)) {
            return listing;
        }
        listing = null;
        totals = null;
        var nativeListing = current.getAvailableStacks();
        if (observed != null && observed.stayedPublished() && nativeListing.getClass() == KeyCounter.class) {
            var ranks = StableVariantRanks.capture(nativeListing);
            if (ranks.isValid()) {
                var prepared = StorageBusNetworkTotals.captureBusListing(nativeListing, observed, ranks);
                if (prepared != null && observed.stayedPublished()) {
                    listing = nativeListing;
                    totals = prepared;
                }
            }
        }
        // Unrecognized subtrees still execute their full reads at the original call site.
        if (totals == null) retry = 15;
        return nativeListing;
    }
}
