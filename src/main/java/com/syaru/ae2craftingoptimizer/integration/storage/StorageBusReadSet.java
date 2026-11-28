package com.syaru.ae2craftingoptimizer.integration.storage;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** The ordered mount contributions observed around one original network read. */
public final class StorageBusReadSet<K> {
    private final List<CompositeStoragePublication.Delta<K>> mounts = new ArrayList<>();
    private List<Function<K, BigInteger>> exactAmounts;

    public boolean add(CompositeStoragePublication<K> source) {
        var publication = source.latest();
        if (publication == null) {
            return false;
        }
        mounts.add(publication);
        return true;
    }

    boolean addExact(CompositeStoragePublication<K> source, Function<K, BigInteger> amount) {
        if (!add(source)) return false;
        if (exactAmounts == null) exactAmounts = new ArrayList<>();
        exactAmounts.add(amount);
        return true;
    }

    boolean hasExactAmounts() {
        return exactAmounts != null && exactAmounts.size() == mounts.size();
    }

    BigInteger exactAmount(K key) {
        var total = BigInteger.ZERO;
        for (var read : exactAmounts) total = total.add(read.apply(key));
        return total;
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
        List<BridgedChange<K>> bridged = null;
        for (int i = 0; i < mounts.size(); i++) {
            var current = mounts.get(i);
            var last = previous.mounts.get(i);
            if (!current.retainsLayout(last)) return false;
            if (current != last && current.previousGeneration() != last.generation()) {
                var changes = current.source().changesSince(current, last);
                if (changes == null) return false;
                if (!changes.isEmpty()) {
                    if (bridged == null) bridged = new ArrayList<>();
                    bridged.add(new BridgedChange<>(i, changes));
                }
            }
        }
        int bridge = 0;
        for (int i = 0; i < mounts.size(); i++) {
            var current = mounts.get(i);
            var last = previous.mounts.get(i);
            if (current == last) continue;
            List<CompositeStoragePublication.Change<K>> changes;
            if (current.previousGeneration() == last.generation()) {
                changes = current.changes();
            } else if (bridged != null && bridge < bridged.size() && bridged.get(bridge).mountIndex() == i) {
                changes = bridged.get(bridge++).changes();
            } else {
                continue;
            }
            for (var change : changes) {
                if (!collect.test(change)) return false;
            }
        }
        return true;
    }

    private record BridgedChange<K>(int mountIndex, List<CompositeStoragePublication.Change<K>> changes) {}
}
