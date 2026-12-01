package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.integration.storage.SparseWatcherDelivery;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusNetworkTotals;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.List;
import java.util.function.ObjLongConsumer;
import java.util.function.Predicate;

/** Connects the audited watcher copy points to the existing refresh lifecycle. */
public interface StorageWatcherHistoryAccess {
    boolean PUBLISHED_DELTA_REFRESH = Boolean.getBoolean("aco.measure.publishedDeltaRefresh")
            || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested();

    default void aco$stopPositiveVisit() {}
    default void aco$endPositiveVisit() {}

    default int aco$bindAfterNative(KeyCounter current, Object2LongMap<AEKey> previous) { return -1; }

    default boolean aco$commitAfterNative(Object2LongMap<AEKey> previous) { return false; }

    boolean aco$advancePublishedStorage(KeyCounter current, Object2LongMap<AEKey> previous,
            Predicate<List<StorageBusNetworkTotals.Amount>> canNotifyChanges, ObjLongConsumer<AEKey> notifyChange);

    void aco$capturePublishedStorageOrder(KeyCounter current);

    default boolean aco$hasLevelEmitterContinuation() {
        return false;
    }

    default SparseWatcherDelivery aco$watcherDelivery() {
        return null;
    }

    boolean aco$matchesWatcherHistory(KeyCounter current);

    boolean aco$applyUnwatchedAmounts(KeyCounter current, Object2LongMap<AEKey> previous,
            Predicate<AEKey> hasNoRecipient, ObjLongConsumer<AEKey> notifyChange);

    boolean aco$updateWatcherAmounts(KeyCounter current, Object2LongMap<AEKey> previous);

    void aco$beginWatcherHistory(int previousSize);

    void aco$recordWatcherAmount(AEKey key, long amount);

    void aco$finishWatcherHistory();
}
