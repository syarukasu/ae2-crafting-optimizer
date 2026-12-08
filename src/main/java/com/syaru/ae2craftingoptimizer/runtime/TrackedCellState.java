package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;

/**
 * Change journal of one tracked cell: a version bumped on every MODULATE mutation that moved
 * something, the keys it touched since the consuming ledger last drained them, and a full-sync flag
 * for everything the journal cannot describe (first bind, overflowing journal, foreign consumer).
 */
public final class TrackedCellState {
    private static final int DIRTY_LIMIT = 4096;

    private final ObjectLinkedOpenHashSet<AEKey> dirtyKeys = new ObjectLinkedOpenHashSet<>();
    private long version = 1;
    private boolean fullSyncNeeded = true;
    private Object consumer;

    /** MODULATE insert or extract that moved more than 0 of {@code key}. */
    public void onMutation(AEKey key) {
        version++;
        if (fullSyncNeeded) {
            return;
        }
        if (dirtyKeys.size() >= DIRTY_LIMIT) {
            requestFullSync();
        } else {
            dirtyKeys.add(key);
        }
    }

    /** The journal can no longer describe the change (storage replaced, journal overflow). */
    public void requestFullSync() {
        version++;
        dirtyKeys.clear();
        fullSyncNeeded = true;
    }

    public long version() {
        return version;
    }

    /** Whether {@code reader} may consume the journal instead of listing the whole cell. */
    public boolean journalUsableBy(Object reader) {
        return !fullSyncNeeded && consumer == reader;
    }

    /** {@code reader} has just listed the whole cell and consumes the journal from now on. */
    public void claim(Object reader) {
        consumer = reader;
        fullSyncNeeded = false;
        dirtyKeys.clear();
    }

    /** {@code reader} stops consuming; the next reader starts with a full listing. */
    public void release(Object reader) {
        if (consumer == reader) {
            consumer = null;
            requestFullSync();
        }
    }

    /** The touched keys, in first-touch order; the consumer clears them with {@link #drained()}. */
    public ObjectLinkedOpenHashSet<AEKey> dirtyKeys() {
        return dirtyKeys;
    }

    public void drained() {
        dirtyKeys.clear();
    }
}
