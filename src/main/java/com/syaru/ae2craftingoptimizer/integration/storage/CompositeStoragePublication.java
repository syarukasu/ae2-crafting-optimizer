package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.ArrayList;
import java.util.List;

/** A server-thread publication from one CompositeStorage cache. */
public final class CompositeStoragePublication<K> {
    private static final int MAX_RETAINED_CHANGES = 256;
    private long generation;
    private boolean updating;
    private boolean interrupted;
    private long previousGeneration;
    private List<Change<K>> pending;
    private Delta<K> latest;
    private long contentStartedAt;
    private long previousContentStartedAt;
    private List<Change<K>> lastContentChanges;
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
                var changes = pending == null ? List.<Change<K>>of() : List.copyOf(pending);
                long observation = ++generation;
                if (previousGeneration < 0) {
                    // A failed or interrupted update ends every earlier continuity proof.
                    contentStartedAt = observation;
                    lastContentChanges = null;
                } else if (!changes.isEmpty()) {
                    previousContentStartedAt = contentStartedAt;
                    contentStartedAt = observation;
                    lastContentChanges = changes.size() <= MAX_RETAINED_CHANGES ? changes : null;
                }
                // Each successful observation has its own token, even when the contents stayed the same.
                latest = new Delta<>(this, previousGeneration, observation, changes);
            } else {
                lastContentChanges = null;
            }
        } finally {
            pending = null;
            updating = false;
        }
    }

    List<Change<K>> changesAcrossEmptyUpdates(Delta<K> current, Delta<K> previous) {
        if (latest() != current || previous.source() != this || previous.generation() >= current.generation()) {
            return null;
        }
        if (previous.generation() >= contentStartedAt) return List.of();
        // Retain one actual change across any number of successful empty observations.
        // A second actual change, an invalidation or a large earlier delta requires the native read.
        return previous.generation() >= previousContentStartedAt ? lastContentChanges : null;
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
