package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;

/** Connects the audited watcher copy points to the existing refresh lifecycle. */
public interface StorageWatcherHistoryAccess {
    boolean aco$matchesWatcherHistory(KeyCounter current);

    boolean aco$updateWatcherAmounts(KeyCounter current, Object2LongMap<AEKey> previous);

    void aco$beginWatcherHistory(int previousSize);

    void aco$recordWatcherAmount(AEKey key, long amount);

    void aco$finishWatcherHistory();
}
