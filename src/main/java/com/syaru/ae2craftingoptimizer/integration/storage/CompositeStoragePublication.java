package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** A server-thread publication from one CompositeStorage cache. */
public final class CompositeStoragePublication<K> {
    private static final int MAX_RETAINED_CHANGES = 256;
    private long generation;
    private boolean updating;
    private boolean interrupted;
    private boolean pendingLayoutChange;
    private boolean pendingUntrackedLayoutChange;
    private List<K> pendingMembership;
    private long previousGeneration;
    private List<Change<K>> pending;
    private Delta<K> latest;
    private long contentStartedAt;
    private long historyStartsAt;
    private long layoutChangedAt;
    private long untrackedLayoutChangedAt;
    private int retainedChanges;
    private ArrayDeque<Delta<K>> history;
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

    public void recordLayoutChange() {
        if (updating && !interrupted) {
            pendingLayoutChange = true;
            pendingUntrackedLayoutChange = true;
        }
    }

    /** Changed traversal slots, with all affected keys still recorded by the writer. */
    void recordOrderChange() {
        if (updating && !interrupted) pendingLayoutChange = true;
    }

    void recordMembershipChange(K key) {
        if (!updating || interrupted) return;
        pendingLayoutChange = true;
        if (pendingMembership == null) pendingMembership = new ArrayList<>();
        pendingMembership.add(key);
    }

    public void discardUntrackedUpdate() {
        if (updating) {
            interrupted = true;
        } else {
            latest = null;
            clearHistory(generation);
        }
    }

    public void finishUpdate(boolean success) {
        try {
            if (success && !interrupted) {
                var changes = pending == null ? List.<Change<K>>of() : List.copyOf(pending);
                long observation = ++generation;
                if (previousGeneration < 0) {
                    // A failed or interrupted update ends every earlier continuity proof.
                    contentStartedAt = observation;
                    clearHistory(observation);
                    untrackedLayoutChangedAt = observation;
                } else if (!changes.isEmpty() || pendingLayoutChange) {
                    contentStartedAt = observation;
                }
                if (pendingLayoutChange) layoutChangedAt = observation;
                if (pendingUntrackedLayoutChange) untrackedLayoutChangedAt = observation;
                // Each successful observation has its own token, even when the contents stayed the same.
                var membership = pendingMembership == null ? List.<K>of() : List.copyOf(pendingMembership);
                latest = new Delta<>(this, previousGeneration, observation, changes, membership);
                if (previousGeneration >= 0 && retainedSize(latest) != 0) retain(latest);
            } else {
                clearHistory(generation);
            }
        } finally {
            pending = null;
            pendingLayoutChange = false;
            pendingUntrackedLayoutChange = false;
            pendingMembership = null;
            updating = false;
        }
    }

    private void retain(Delta<K> delta) {
        int count = retainedSize(delta);
        if (count > MAX_RETAINED_CHANGES) {
            clearHistory(delta.generation());
            return;
        }
        if (history == null) history = new ArrayDeque<>();
        while (retainedChanges + count > MAX_RETAINED_CHANGES) {
            var expired = history.removeFirst();
            historyStartsAt = expired.generation();
            retainedChanges -= retainedSize(expired);
        }
        history.addLast(delta);
        retainedChanges += count;
    }

    private static int retainedSize(Delta<?> delta) {
        return delta.changes().size() + delta.membershipChanges().size();
    }

    private void clearHistory(long observation) {
        if (history != null) history.clear();
        historyStartsAt = observation;
        retainedChanges = 0;
    }

    List<Change<K>> changesSince(Delta<K> current, Delta<K> previous) {
        if (latest() != current || previous.source() != this || previous.generation() >= current.generation()) {
            return null;
        }
        if (previous.generation() >= contentStartedAt) return List.of();
        if (previous.generation() < historyStartsAt || history == null) return null;
        List<Change<K>> changes = null;
        ArrayList<Change<K>> combined = null;
        for (var delta : history) {
            if (delta.generation() <= previous.generation()) continue;
            if (changes == null) {
                changes = delta.changes();
            } else {
                if (combined == null) combined = new ArrayList<>(changes);
                combined.addAll(delta.changes());
            }
        }
        return combined != null ? combined : changes;
    }

    public record Change<K>(K key, long before, long after) {}

    public record Delta<K>(CompositeStoragePublication<K> source, long previousGeneration,
            long generation, List<Change<K>> changes, List<K> membershipChanges) {
        public Delta(CompositeStoragePublication<K> source, long previousGeneration,
                long generation, List<Change<K>> changes) {
            this(source, previousGeneration, generation, changes, List.of());
        }

        boolean retainsMembership(Delta<K> previous, Predicate<K> relevant) {
            if (source.latest() != this) return false;
            if (retainsLayout(previous)) return true;
            if (previous == null || previous.source != source
                    || previous.generation < source.untrackedLayoutChangedAt || previous.generation >= generation) {
                return false;
            }
            if (previous.generation == previousGeneration) {
                return membershipChanges.stream().noneMatch(relevant);
            }
            if (previous.generation < source.historyStartsAt) return false;
            if (source.history != null) {
                for (var delta : source.history) {
                    if (delta.generation > previous.generation
                            && delta.membershipChanges.stream().anyMatch(relevant)) return false;
                }
            }
            return true;
        }

        boolean retainsLayout(Delta<K> previous) {
            return previous != null && previous.source == source
                    && (previous == this || (source.latest() == this
                            && previous.generation < generation && previous.generation >= source.layoutChangedAt));
        }

        public boolean followsUnchanged(Delta<K> previous) {
            return previous != null && previous.source == source
                    && (previous == this || (source.latest() == this
                            && previous.generation < generation && previous.generation >= source.contentStartedAt));
        }
    }
}
