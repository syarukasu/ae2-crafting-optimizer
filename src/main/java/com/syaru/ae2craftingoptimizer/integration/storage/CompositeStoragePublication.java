package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.ArrayList;
import java.util.List;

/** A server-thread publication from one CompositeStorage cache. */
public final class CompositeStoragePublication<K> {
    private long generation;
    private boolean updating;
    private boolean interrupted;
    private long previousGeneration;
    private List<Change<K>> pending;
    private Delta<K> latest;
    private volatile boolean revoked;

    public Delta<K> latest() {
        var observed = latest;
        return revoked ? null : observed;
    }

    // A foreign cell writer can revoke a retained source without editing the owner's update state.
    void revoke() {
        revoked = true;
    }

    public boolean beginUpdate() {
        if (updating) {
            // A reentrant refresh uses the original buffers. Its result cannot compose with this delta.
            interrupted = true;
            return false;
        }
        updating = true;
        interrupted = false;
        previousGeneration = latest == null ? -1 : latest.generation();
        latest = null;
        return true;
    }

    public void record(K key, long before, long after) {
        if (!updating || interrupted || before == after) {
            return;
        }
        if (pending == null) {
            pending = new ArrayList<>();
        }
        pending.add(new Change<>(key, before, after));
    }

    public void finishUpdate(boolean success) {
        try {
            if (success && !interrupted) {
                latest = new Delta<>(this, previousGeneration, ++generation,
                        pending == null ? List.of() : List.copyOf(pending));
            }
        } finally {
            pending = null;
            updating = false;
        }
    }

    public record Change<K>(K key, long before, long after) {}

    public record Delta<K>(CompositeStoragePublication<K> source, long previousGeneration,
            long generation, List<Change<K>> changes) {
        public boolean followsUnchanged(Delta<K> previous) {
            return previous != null && previous.source == source
                    && (previous == this || (previous.generation == previousGeneration && changes.isEmpty()));
        }
    }
}
