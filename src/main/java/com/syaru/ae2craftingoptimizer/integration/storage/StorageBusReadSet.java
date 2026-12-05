package com.syaru.ae2craftingoptimizer.integration.storage;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** The ordered mount contributions observed around one original network read. */
public final class StorageBusReadSet<K> {
    private static final BigInteger NATIVE_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private final List<CompositeStoragePublication.Delta<K>> mounts = new ArrayList<>();
    private List<Function<K, BigInteger>> exactAmounts;

    private boolean orderedMixed;
    private List<K> projectedKeys;
    private Class<?> excludedKeyType;
    private List<ExcludedMount> excludedMounts;
    private FluxCellListing.LiveRow liveFlux;
    private java.util.Map<Integer, FilteredNetwork<K>> foldedChildren;

    void setLiveFlux(FluxCellListing.LiveRow row) { liveFlux = row; }
    FluxCellListing.LiveRow liveFlux() { return liveFlux; }
    public boolean refreshesRepresentative() { return liveFlux != null; }

    void requirePublishedTarget() { orderedMixed = true; }
    public boolean requiresPublishedTarget() { return orderedMixed; }

    /** This read set proves filtered rows, never an unfiltered counter. */
    void restrictTo(K key, Class<?> excluded) {
        restrictTo(List.of(key), excluded, List.of());
    }

    void restrictTo(List<K> keys, Class<?> excluded, List<ExcludedMount> orderedMounts) {
        projectedKeys = List.copyOf(keys);
        excludedKeyType = excluded;
        excludedMounts = List.copyOf(orderedMounts);
    }

    boolean projectionOnly() { return projectedKeys != null; }

    boolean hasFilteredNetworks() { return foldedChildren != null; }

    boolean hasOnlySource(CompositeStoragePublication<K> source) {
        return mounts.size() == 1 && mounts.get(0).source() == source;
    }

    boolean excludesKey(K key) {
        return excludedKeyType != null && key != null && key.getClass() == excludedKeyType;
    }

    void guard(java.util.function.BooleanSupplier validate) {
        if (nativeValidators == null) nativeValidators = new java.util.ArrayList<>();
        nativeValidators.add(validate);
    }

    private java.util.BitSet ordinaryLeaves;
    private java.util.List<java.util.function.BooleanSupplier> nativeValidators;

    public boolean addNativeExact(CompositeStoragePublication<K> journal, java.util.function.Function<K, java.math.BigInteger> amount, java.util.function.BooleanSupplier validator) {
        java.util.Objects.requireNonNull(validator);
        if (!addExact(journal, amount)) return false;
        if (ordinaryLeaves == null) {
            ordinaryLeaves = new java.util.BitSet();
            if (nativeValidators == null) nativeValidators = new java.util.ArrayList<>();
        }
        ordinaryLeaves.set(exactAmounts.size() - 1);
        nativeValidators.add(validator);
        return true;
    }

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

    /** A filtered bus contributes one native counter. Observe every child journal, but add its sum once. */
    boolean addFilteredNetwork(StorageBusReadSet<K> child) {
        return addFilteredNetwork(child, List.of());
    }

    boolean addFilteredNetwork(StorageBusReadSet<K> child, List<K> excluded) {
        if (!child.hasExactAmounts() || child.projectionOnly() || !child.stayedPublished()
                || child.mounts.isEmpty() || liveFlux != null && child.liveFlux != null
                || child.liveFlux != null && !excluded.isEmpty()) return false;
        int first = mounts.size();
        if (foldedChildren == null) foldedChildren = new java.util.HashMap<>();
        foldedChildren.put(first, new FilteredNetwork<>(child, excluded));
        if (exactAmounts == null) exactAmounts = new ArrayList<>();
        if (ordinaryLeaves == null) ordinaryLeaves = new java.util.BitSet();
        mounts.addAll(child.mounts);
        var childFlux = child.liveFlux;
        exactAmounts.add(key -> excluded.contains(key) || childFlux != null && childFlux.key().equals(key)
                ? BigInteger.ZERO : child.exactAmount(key).min(NATIVE_MAX));
        for (int i = first + 1; i < mounts.size(); i++) exactAmounts.add(key -> BigInteger.ZERO);
        ordinaryLeaves.set(first, mounts.size());
        if (childFlux != null) liveFlux = childFlux;
        guard(child::stayedPublished);
        return true;
    }

    private record FilteredNetwork<K>(StorageBusReadSet<K> read, List<K> excluded) {}

    public boolean hasExactAmounts() {
        return exactAmounts != null && exactAmounts.size() == mounts.size();
    }

    public java.math.BigInteger exactAmount(K key) {
        if (!includesProjectedKey(key)) return BigInteger.valueOf(-1L);
        if (liveFlux != null && liveFlux.key().equals(key)) return BigInteger.valueOf(liveFlux.amount());
        return exactJournalAmount(key);
    }

    BigInteger exactJournalAmount(K key) {
        BigInteger invalid = BigInteger.valueOf(-1L);
        if (exactAmounts == null) return java.math.BigInteger.ZERO;
        if (ordinaryLeaves == null) {
            java.math.BigInteger sum = java.math.BigInteger.ZERO;
            for (var source : exactAmounts) {
                java.math.BigInteger value = source.apply(key);
                if (value.signum() < 0) return invalid;
                sum = sum.add(value);
            }
            return sum;
        }
        // The mixed read reproduces the native KeyCounter, separately from exact inventory snapshots.
        long total = 0L;
        int index = 0;
        for (var source : exactAmounts) {
            java.math.BigInteger value = source.apply(key);
            if (value.signum() < 0) return invalid;
            if (ordinaryLeaves.get(index++)) {
                if (value.bitLength() > 63) return invalid;
                long amount = value.longValue();
                if (amount > java.lang.Long.MAX_VALUE - total) return invalid;
                total += amount;
            } else if (value.getClass() == BigInteger.class && total >= 0L) {
                if (value.bitLength() > 63) {
                    total = Long.MAX_VALUE;
                } else {
                    long amount = value.longValue();
                    total = amount > Long.MAX_VALUE - total ? Long.MAX_VALUE : total + amount;
                }
            } else {
                total = value.add(BigInteger.valueOf(total)).min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
            }
        }
        return java.math.BigInteger.valueOf(total);
    }

    private boolean includesProjectedKey(K key) {
        if (projectedKeys == null) return true;
        for (K selected : projectedKeys) {
            if (selected.equals(key)) return true;
        }
        return false;
    }

    public boolean stayedPublished() {
        if (liveFlux != null && !liveFlux.stillCurrent()) return false;
        if (nativeValidators != null) {
            for (java.util.function.BooleanSupplier validator : nativeValidators) {
                if (!validator.getAsBoolean()) return false;
            }
        }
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
        if (liveFlux != null || !sameFold(previous)) {
            return false;
        }
        for (int i = 0; i < mounts.size(); i++) {
            if (!mounts.get(i).followsUnchanged(previous.mounts.get(i))) {
                return false;
            }
        }
        return true;
    }

    boolean retainsMembership(StorageBusReadSet<K> previous, Predicate<K> relevant) {
        if (!sameFold(previous)) return false;
        for (int i = 0; i < mounts.size(); i++) {
            if (!mounts.get(i).retainsMembership(previous.mounts.get(i), relevant)) return false;
        }
        return true;
    }

    public boolean collectChangesSince(StorageBusReadSet<K> previous,
            Predicate<CompositeStoragePublication.Change<K>> collect) {
        if (!sameFold(previous)) {
            return false;
        }
        // Validate every mount first, including repeated instances, before exposing any delta.
        List<BridgedChange<K>> bridged = null;
        int firstCandidate = mounts.size();
        for (int i = 0; i < mounts.size(); i++) {
            var current = mounts.get(i);
            var last = previous.mounts.get(i);
            if (!current.retainsLayout(last)) return false;
            if (current == last) continue;
            if (current.previousGeneration() == last.generation()) {
                firstCandidate = Math.min(firstCandidate, i);
            } else {
                var changes = current.source().changesSince(current, last);
                if (changes == null) return false;
                if (!changes.isEmpty()) {
                    firstCandidate = Math.min(firstCandidate, i);
                    if (bridged == null) bridged = new ArrayList<>();
                    bridged.add(new BridgedChange<>(i, changes));
                }
            }
        }
        int bridge = 0;
        for (int i = firstCandidate; i < mounts.size(); i++) {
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

    private boolean sameFold(StorageBusReadSet<K> previous) {
        return previous != null && mounts.size() == previous.mounts.size()
                && orderedMixed == previous.orderedMixed && hasExactAmounts() == previous.hasExactAmounts()
                && excludedKeyType == previous.excludedKeyType && sameProjection(previous)
                && (liveFlux == null ? previous.liveFlux == null : liveFlux.follows(previous.liveFlux))
                && java.util.Objects.equals(ordinaryLeaves, previous.ordinaryLeaves)
                && sameFilteredNetworks(previous);
    }

    private boolean sameFilteredNetworks(StorageBusReadSet<K> previous) {
        if (foldedChildren == null || previous.foldedChildren == null) {
            return foldedChildren == previous.foldedChildren;
        }
        if (!foldedChildren.keySet().equals(previous.foldedChildren.keySet())) return false;
        for (var entry : foldedChildren.entrySet()) {
            var current = entry.getValue();
            var before = previous.foldedChildren.get(entry.getKey());
            if (!current.excluded().equals(before.excluded()) || !current.read().sameFold(before.read())) return false;
        }
        return true;
    }

    private boolean sameProjection(StorageBusReadSet<K> previous) {
        if (projectedKeys == null || previous.projectedKeys == null) return projectedKeys == previous.projectedKeys;
        if (projectedKeys.size() != previous.projectedKeys.size()
                || excludedMounts.size() != previous.excludedMounts.size()) return false;
        for (int i = 0; i < projectedKeys.size(); i++) {
            if (projectedKeys.get(i) != previous.projectedKeys.get(i)) return false;
        }
        for (int i = 0; i < excludedMounts.size(); i++) {
            var current = excludedMounts.get(i);
            var prior = previous.excludedMounts.get(i);
            if (current.mount() != prior.mount() || current.prefixMounts() != prior.prefixMounts()
                    || current.present() != prior.present()) return false;
        }
        return true;
    }

    /** A hidden mount can still affect the private counter's table order. */
    record ExcludedMount(Object mount, int prefixMounts, boolean present) {}

    private record BridgedChange<K>(int mountIndex, List<CompositeStoragePublication.Change<K>> changes) {}
}
