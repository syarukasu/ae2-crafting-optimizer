package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;

/**
 * Keeps an owned subtree's private listing at the filtered bus. An unknown
 * leaf or a change to key membership/order uses the delegate's listing.
 */
public final class StorageBusListing {
    private MEStorage delegate;
    private KeyCounter listing;
    private StorageBusNetworkTotals totals;
    private int retry;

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
                var prepared = StorageBusNetworkTotals.capture(nativeListing, observed, true, ranks);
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
