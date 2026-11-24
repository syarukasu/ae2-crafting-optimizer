package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** The ordered mount contributions observed around one original network read. */
public final class StorageBusReadSet<K> {
    private final List<CompositeStoragePublication.Delta<K>> mounts = new ArrayList<>();

    public boolean add(CompositeStoragePublication<K> source) {
        var publication = source.latest();
        if (publication == null) {
            return false;
        }
        mounts.add(publication);
        return true;
    }

    public boolean stayedPublished() {
        for (var mount : mounts) {
            if (mount.source().latest() != mount) {
                return false;
            }
        }
        return true;
    }

    public boolean hasMultipleMounts() {
        return mounts.size() > 1;
    }

    public boolean followsUnchanged(StorageBusReadSet<K> previous) {
        if (previous == null || mounts.size() != previous.mounts.size()) {
            return false;
        }
        for (int i = 0; i < mounts.size(); i++) {
            if (!mounts.get(i).followsUnchanged(previous.mounts.get(i))) {
                return false;
            }
        }
        return true;
    }

    public boolean collectChangesSince(StorageBusReadSet<K> previous,
            Predicate<CompositeStoragePublication.Change<K>> collect) {
        if (previous == null || mounts.size() != previous.mounts.size()) {
            return false;
        }
        // Validate every mount first, including repeated instances, before exposing any delta.
        for (int i = 0; i < mounts.size(); i++) {
            var current = mounts.get(i);
            var last = previous.mounts.get(i);
            if (current.source() != last.source()
                    || (current != last && current.previousGeneration() != last.generation())) {
                return false;
            }
        }
        for (int i = 0; i < mounts.size(); i++) {
            var current = mounts.get(i);
            if (current != previous.mounts.get(i)) {
                for (var change : current.changes()) {
                    if (!collect.test(change)) return false;
                }
            }
        }
        return true;
    }
}
