package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.storage.MEStorage;
import java.util.List;
import java.util.NavigableMap;

/** The mounted inventories of a network storage. */
public interface MountTable {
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
