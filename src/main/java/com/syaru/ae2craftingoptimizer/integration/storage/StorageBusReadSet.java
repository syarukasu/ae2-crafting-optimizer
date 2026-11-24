package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.ArrayList;
import java.util.List;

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
}
