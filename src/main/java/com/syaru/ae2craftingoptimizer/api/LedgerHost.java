package com.syaru.ae2craftingoptimizer.api;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.runtime.FlatNetworkLedger;
import it.unimi.dsi.fastutil.objects.Object2LongMap;

/** The storage service of one grid, as the ledger needs it. */
public interface LedgerHost {
    NetworkStorage aco$storage();

    KeyCounter aco$cachedStacks();

    Object2LongMap<AEKey> aco$cachedAmounts();

    /** The vanilla watcher notification for one key. */
    void aco$post(AEKey what, long amount);

    /** The ledger that maintains this grid's cached inventory. */
    FlatNetworkLedger aco$ledger();
}
