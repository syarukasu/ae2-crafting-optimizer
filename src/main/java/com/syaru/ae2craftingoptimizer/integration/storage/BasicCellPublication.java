package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.LinkedHashMap;
import java.util.Map;

/** Coalesces actual basic-cell writes from the native storage thread. */
public final class BasicCellPublication<K> {
    private final Object map;
    private final CompositeStoragePublication<K> publication = new CompositeStoragePublication<>();
    private Map<K, CompositeStoragePublication.Change<K>> dirty;
    private int publishedSize;
    private boolean pending;

    public BasicCellPublication(Object map, int size) {
        this.map = map;
        publishedSize = size;
        // An empty initial delta seeds a new identity. A consumer still needs its native full read.
        publication.beginUpdate();
        publication.finishUpdate(true);
    }

    public boolean belongsTo(Object amounts) {
        return map == amounts;
    }

    public void beginWrite() {
        if (!pending) {
            // Existing readers must see that their previously captured version has expired.
            publication.beginUpdate();
            pending = true;
        }
    }

    public boolean recordWrite(K key, long before, long after, int size) {
        var preceding = dirty == null ? null : dirty.get(key);
        if (preceding != null && preceding.after() != before) return false;
        if (before == after) return true;
        // Adding or removing a row can move native hash slots even when a later write
        // restores the original amount. Keep that boundary when coalescing the delta.
        if (before == 0L || after == 0L) publication.recordMembershipChange(key);
        if (dirty == null) dirty = new LinkedHashMap<>();
        long original = preceding == null ? before : preceding.before();
        if (original == after) {
            dirty.remove(key);
        } else {
            dirty.put(key, new CompositeStoragePublication.Change<>(key, original, after));
        }
        // Once a delta costs more entries than the cell listing, let the consumer reseed.
        return dirty.size() <= Math.max(size, publishedSize);
    }

    public CompositeStoragePublication<K> publish(int size) {
        if (pending) {
            if (dirty != null) {
                for (var change : dirty.values()) {
                    publication.record(change.key(), change.before(), change.after());
                }
                dirty = null;
            }
            publication.finishUpdate(true);
            pending = false;
        }
        publishedSize = size;
        return publication;
    }

    public void invalidate() {
        publication.revoke();
    }
}
