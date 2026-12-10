package com.syaru.ae2craftingoptimizer.v3.ledger;

/**
 * Callback interface projecting differential ledger updates to AE2 {@code IStorageWatcher}s.
 */
@FunctionalInterface
public interface StorageWatcherSink {

    /**
     * Notifies watchers that {@code keyId} now has the given clamped {@code long} total.
     *
     * @param keyId dense key ID
     * @param clampedAmount clamped quantity in {@code [0, Long.MAX_VALUE]}
     */
    void onKeyChanged(int keyId, long clampedAmount);
}
