package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.List;
import java.util.NavigableMap;

/** The storage service of one grid, as the ledger needs it. */
public interface LedgerHost {
    NetworkStorage aco$storage();

    KeyCounter aco$cachedStacks();

    Object2LongMap<AEKey> aco$cachedAmounts();

    /** The vanilla watcher notification for one key. */
    void aco$post(AEKey what, long amount);

    /** The ledger that maintains this grid's cached inventory. */
    FlatNetworkLedger aco$ledger();

    /** The mounted inventories of a network storage. */
    interface Mounts {
        NavigableMap<Integer, List<MEStorage>> aco$mounts();

        boolean aco$mountsInUse();

        /**
         * A ledger update at cascade depth {@code depth} lists the mounts (0: it has finished). While it lists, the
         * network storage is marked in use as AE2's own listing marks it, and a listing that reaches it closes a cycle.
         */
        void aco$ledgerListing(int depth);

        /** Bumped on every mount and unmount. */
        int aco$mountGeneration();

        /** The storage service whose ledger maintains this network storage, once that ledger has updated; else null. */
        LedgerHost aco$ledgerHost();

        /** {@code host}'s ledger maintains this network storage: storage buses of other grids may read it. */
        void aco$bindLedgerHost(LedgerHost host);
    }
}
