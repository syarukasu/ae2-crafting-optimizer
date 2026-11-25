package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;

/** Connects the audited watcher copy points to the existing refresh lifecycle. */
public interface StorageWatcherHistoryAccess {
    boolean aco$matchesWatcherHistory(KeyCounter current);

    void aco$beginWatcherHistory();

    void aco$recordWatcherAmount(AEKey key, long amount);

    void aco$finishWatcherHistory();
}
