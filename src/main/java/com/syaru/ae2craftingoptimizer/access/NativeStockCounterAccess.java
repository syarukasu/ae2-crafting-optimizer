package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;

/** Saturating positive writes to an existing native primary group. */
public interface NativeStockCounterAccess {
    boolean aco$tryAddPositiveStoredAmount(AEKey key, long amount);

    interface Variant {
        void aco$addPositiveStoredAmount(AEKey key, long amount);
    }
}
