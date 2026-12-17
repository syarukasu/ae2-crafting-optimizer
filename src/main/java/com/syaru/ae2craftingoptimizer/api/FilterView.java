package com.syaru.ae2craftingoptimizer.api;

import appeng.api.stacks.AEKey;

/** Whether an AE2 inventory handler filters what it lists. */
public interface FilterView {
    boolean aco$filtersListing();

    boolean aco$canWatchListing();

    long aco$listingVersion();

    boolean aco$allowsListedKey(AEKey key);

    /** Other partitions may change in place, even without a setter call. */
    default boolean aco$fixedPartition() {
        return false;
    }
}
