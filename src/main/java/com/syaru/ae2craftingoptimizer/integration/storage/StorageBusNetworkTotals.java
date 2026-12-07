package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Owns the derived long network total for unchanged KeyCounter index topology. */
public final class StorageBusNetworkTotals {
    private static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private final KeyCounter totals;
    private final Set<Object> primaryKeys;
    private final boolean publishedOnly;
    private boolean privateBusListing;
    private Set<Object> frozenSorted;
    private final KeyCounter publishedCounter;
    private final Map<AEKey, Slot> publishedOrder;
    private final List<Slot> publishedRows;
    private StorageBusReadSet<AEKey> appliedMounts;
    private Set<AEKey> boundedExactKeys;

    private StorageBusNetworkTotals(KeyCounter seed, StorageBusReadSet<AEKey> appliedMounts,
            Set<Object> primaryKeys, Map<AEKey, Slot> publishedOrder, List<Slot> publishedRows,
            boolean publishedOnly) {
        this.publishedOnly = publishedOnly;
        // A published-only snapshot updates the live counter in place. Its slots keep
        // the previous amounts and need no second set of native variant tables.
        totals = publishedOnly ? null : new KeyCounter();
        if (totals != null) totals.addAll(seed);
        this.appliedMounts = appliedMounts;
        this.primaryKeys = primaryKeys;
        this.publishedCounter = seed;
        this.publishedOrder = publishedOrder;
        this.publishedRows = publishedRows;
    }

    public static StorageBusNetworkTotals capture(KeyCounter seed, StorageBusReadSet<AEKey> appliedMounts,
            boolean retainPublishedOrder) {
        return capture(seed, appliedMounts, retainPublishedOrder, null);
    }

    public static StorageBusNetworkTotals capture(KeyCounter seed, StorageBusReadSet<AEKey> appliedMounts,
            boolean retainPublishedOrder, StableVariantRanks ranks) {
        return capture(seed, appliedMounts, retainPublishedOrder, ranks, false);
    }

    static StorageBusNetworkTotals captureBusListing(KeyCounter seed, StorageBusReadSet<AEKey> appliedMounts,
            StableVariantRanks ranks) {
        return capture(seed, appliedMounts, true, ranks, true);
    }

    private static StorageBusNetworkTotals capture(KeyCounter seed, StorageBusReadSet<AEKey> appliedMounts,
            boolean retainPublishedOrder, StableVariantRanks ranks, boolean privateBusListing) {
        if (appliedMounts.projectionOnly()) return null;
        if (!retainPublishedOrder && !appliedMounts.hasMultipleMounts()) return null;
        if (appliedMounts.requiresPublishedTarget() && (!retainPublishedOrder || ranks == null)) {
            InfinityRefreshTrace.count("totals.capture.noPublishedOrder", 1);
            return null;
        }
        boolean publishedOnly = appliedMounts.requiresPublishedTarget();
        var liveFlux = appliedMounts.liveFlux();
        if (liveFlux != null && (!publishedOnly || seed.get(liveFlux.key()) != liveFlux.amount())) return null;
        var indexedGroups = seed.getClass() == KeyCounter.class
                && (Object) seed instanceof FilteredStockMerge.Counter counter && FilteredStockMerge.nativeOwners()
                ? counter.aco$storageGroups() : null;
        boolean adjacentGroups = publishedOnly && indexedGroups != null
                && indexedGroups.getClass() == Reference2ObjectOpenHashMap.class;
        int groupCount = indexedGroups == null ? 16 : indexedGroups.size();
        Set<Object> groups = adjacentGroups ? Set.of()
                : Collections.newSetFromMap(new IdentityHashMap<>(groupCount));
        Map<AEKey, Slot> order = retainPublishedOrder ? new HashMap<>(groupCount + groupCount / 2) : null;
        List<Slot> rows = retainPublishedOrder ? new ArrayList<>(groupCount) : null;
        Set<Object> frozenSorted = null;
        Object previousPrimary = null;
        boolean sorted = false;
        for (var entry : seed) {
            AEKey key = entry.getKey();
            long amount = entry.getLongValue();
            if ((!isStockKey(key, appliedMounts.hasExactAmounts())
                    && (liveFlux == null || !liveFlux.key().equals(key))) || amount <= 0
                    || (!appliedMounts.hasExactAmounts() && amount == Long.MAX_VALUE)
                    ) {
                InfinityRefreshTrace.decline("totals.capture.unsupportedRow", key);
                return null;
            }
            Object primary = key.getPrimaryKey();
            if (primary == null) return null;
            boolean samePrimary = primary == previousPrimary;
            boolean repeat = adjacentGroups ? samePrimary : !groups.add(primary);
            if (!adjacentGroups || !samePrimary) {
                sorted = ranks != null && key.getClass() == AEItemKey.class && ranks.isSorted(seed, primary);
                if (appliedMounts.requiresPublishedTarget() && !sorted && ranks.containsFuzzy(seed, primary)) {
                    InfinityRefreshTrace.count("totals.capture.unprovedFuzzyOrder", 1);
                    return null;
                }
            }
            previousPrimary = primary;
            if (sorted) {
                if (key.getClass() != AEItemKey.class) return null;
                // Distinct equal-rank comparator inputs may have collapsed into one visible representative.
                // Changing any source row in this group requires the native fold.
                if (frozenSorted == null) frozenSorted = Collections.newSetFromMap(new IdentityHashMap<>());
                if (!repeat || !adjacentGroups) frozenSorted.add(primary);
                publishedOnly = true;
            } else if (repeat) {
                // A private bus listing is built from a fresh counter each time. With identical
                // positive source membership and traversal order, its hash layout cannot change.
                if (!retainPublishedOrder || ranks == null || !appliedMounts.hasExactAmounts()
                        || !privateBusListing && !ranks.permits(seed, primary)) return null;
                publishedOnly = true;
            }
            if (order != null) {
                var slot = new Slot(key, rows.size(), amount);
                if (order.put(key, slot) != null) return null;
                rows.add(slot);
            }
        }
        var result = new StorageBusNetworkTotals(seed, appliedMounts, groups, order, rows, publishedOnly);
        result.frozenSorted = frozenSorted;
        result.privateBusListing = privateBusListing;
        return result;
    }

    public boolean write(StorageBusReadSet<AEKey> current, KeyCounter target) {
        if (current.projectionOnly() || current.refreshesRepresentative() || publishedOnly
                || !((Object) target instanceof KeyCounterPrimaryGroupsAccess groups)
                || !target.isEmpty()) {
            return false;
        }
        // AE2 clear() preserves its primary index table. With all the groups already present
        // and one variant per group, addAll cannot alter the native listing or watcher order.
        for (Object primaryKey : primaryKeys) {
            if (!groups.aco$hasPrimaryGroup(primaryKey)) {
                return false;
            }
        }
        if (current.followsUnchanged(appliedMounts)) {
            if (!current.stayedPublished()) return false;
            target.addAll(totals);
            appliedMounts = current;
            return true;
        }
        var changes = positiveQuantityChanges(current);
        if (changes == null || !current.stayedPublished()) return false;
        changes.forEach((key, pending) -> totals.set(key, pending.amount));
        target.addAll(totals);
        rememberExactAmounts(current, changes);
        appliedMounts = current;
        return true;
    }

    public boolean hasPublishedOrder() {
        return publishedOrder != null;
    }

    public int publishedSize() {
        return publishedOrder == null ? -1 : publishedOrder.size();
    }

    boolean hasPreciseOrder(KeyCounter listing) {
        return privateBusListing && listing == publishedCounter;
    }

    boolean canProjectPrecise(AEKey wanted) {
        return plainPreciseKey(wanted) && !frozen(wanted);
    }

    boolean canProjectBusFilter(AEKey wanted) {
        return (plainPreciseKey(wanted) || VerifiedChemicalKey.matches(wanted)) && !frozen(wanted);
    }

    private boolean frozen(AEKey key) {
        return frozenSorted != null && frozenSorted.contains(key.getPrimaryKey());
    }

    /** Resolves a whitelist key to the representative AE2 would deliver in the native loop. */
    AEKey preciseRepresentative(AEKey wanted) {
        var slot = publishedOrder.get(wanted);
        return slot == null ? null : slot.key();
    }

    Amount preciseRow(KeyCounter source, AEKey wanted) {
        var slot = publishedOrder.get(wanted);
        return slot == null ? null : new Amount(slot.key(), source.get(slot.key()), slot.index());
    }

    static boolean plainPreciseKey(AEKey key) {
        return key instanceof AEItemKey item && key.getClass() == AEItemKey.class && !item.hasTag()
                || key instanceof AEFluidKey fluid && key.getClass() == AEFluidKey.class && !fluid.hasTag();
    }

    public boolean matchesPublishedRow(int index, AEKey key, long amount) {
        if (publishedRows == null || index < 0 || index >= publishedRows.size()) return false;
        var slot = publishedRows.get(index);
        return slot.key() == key && previousAmount(key, slot) == amount;
    }

    /**
     * Advances the existing cache only for the same visible key set and representatives.
     * The published KeyCounter is read-only to consumers under IStorageService's contract.
     * Null requests the native refresh before any mutation.
     */
    public List<Amount> advancePublished(StorageBusReadSet<AEKey> current, KeyCounter target,
            Object2LongMap<AEKey> previous, Predicate<AEKey> hasNoWatcher) {
        return advance(current, target, java.util.Objects.requireNonNull(previous), hasNoWatcher);
    }

    /** The enclosing storage bus still runs its normal filter and writes to the network in native order. */
    boolean advanceBusListing(StorageBusReadSet<AEKey> current, KeyCounter target) {
        return advance(current, target, null, key -> true) != null;
    }

    private List<Amount> advance(StorageBusReadSet<AEKey> current, KeyCounter target,
            Object2LongMap<AEKey> previous, Predicate<AEKey> hasNoWatcher) {
        if (current.projectionOnly() || publishedOrder == null || target != publishedCounter) return null;
        if (current.followsUnchanged(appliedMounts)) {
            if (!current.stayedPublished()) return null;
            appliedMounts = current;
            return List.of();
        }
        var changes = positiveQuantityChanges(current);
        if (changes == null) return null;
        var liveFlux = current.liveFlux();
        var refreshed = liveFlux == null ? null : stageLiveFlux(liveFlux, target, previous);
        if (liveFlux != null && refreshed == null) return null;
        var ordered = new ArrayList<Amount>(changes.size());
        for (var change : changes.entrySet()) {
            var key = change.getKey();
            var slot = publishedOrder.get(key);
            long after = change.getValue().amount;
            if (slot == null || slot.key() != key) return null;
            long before = previousAmount(key, slot);
            if (target.get(key) != before
                    || (previous != null && previous.getLong(key) != before)) return null;
            if (before != after) {
                if (!hasNoWatcher.test(key)) return null;
                ordered.add(new Amount(key, after, slot.index()));
            }
        }
        ordered.sort(Comparator.comparingInt(Amount::index));
        if (!current.stayedPublished()) return null;
        for (var entry : ordered) {
            if (totals == null) publishedOrder.get(entry.key()).amount = entry.amount();
            else totals.set(entry.key(), entry.amount());
            target.set(entry.key(), entry.amount());
        }
        if (refreshed != null) {
            // Rebuild only this native one-row group. Neither its primary position nor any
            // other variant table changes. The verified FE key has no callback on insertion.
            refreshed.records().clear();
            refreshed.records().put(liveFlux.key(), liveFlux.amount());
            if (totals != null) totals.set(liveFlux.key(), liveFlux.amount());
            var slot = new Slot(liveFlux.key(), refreshed.index(), liveFlux.amount());
            publishedOrder.put(liveFlux.key(), slot);
            publishedRows.set(refreshed.index(), slot);
        }
        rememberExactAmounts(current, changes);
        appliedMounts = current;
        return ordered;
    }

    @SuppressWarnings("unchecked")
    private FluxReplacement stageLiveFlux(FluxCellListing.LiveRow flux, KeyCounter target, Object2LongMap<AEKey> previous) {
        if (previous == null || !NativeStockCounterAccess.hasPinnedOpenHashTable()
                || !((Object) target instanceof FilteredStockMerge.Counter counter)) return null;
        var prior = publishedOrder.get(flux.key());
        if (prior == null || prior.key().getPrimaryKey() != flux.key().getPrimaryKey()) return null;
        long before = previousAmount(prior.key(), prior);
        if (before <= 0 || previous.getLong(prior.key()) != before) return null;
        var groups = counter.aco$storageGroups();
        if (!(groups.get(flux.key().getPrimaryKey()) instanceof FilteredStockMerge.Group group)) return null;
        var records = group.aco$plainListingRecords();
        if (!FilteredStockMerge.isNativeRecord(records) || !(records instanceof Object2LongOpenHashMap<?> table)
                || table.size() != 1) return null;
        var row = table.object2LongEntrySet().iterator().next();
        return row.getKey() == prior.key() && row.getLongValue() == before
                ? new FluxReplacement((Object2LongOpenHashMap<AEKey>) table, prior.index()) : null;
    }

    private Map<AEKey, Pending> positiveQuantityChanges(StorageBusReadSet<AEKey> current) {
        Map<AEKey, Pending> changes = new HashMap<>();
        boolean readExact = appliedMounts.hasExactAmounts() && current.hasExactAmounts();
        try {
            if (!current.collectChangesSince(appliedMounts, change -> {
                if (frozen(change.key())) return InfinityRefreshTrace.decline("totals.advance.frozenOrder", change.key());
                if (!isStockKey(change.key(), readExact)) return InfinityRefreshTrace.decline("totals.advance.keyOwner", change.key());
                // A mount can change the representative or order when its membership changes.
                if (change.before() <= 0 || change.after() <= 0) {
                    return InfinityRefreshTrace.decline("totals.advance.sourceMembership", change.key());
                }
                AEKey key = change.key();
                if (publishedOrder != null) {
                    // Different mounts can hold distinct, equal keys. The mount journals guarantee that
                    // their membership and representatives remain in place, so update the existing
                    // network representative instead of treating a source alias as a new row.
                    var slot = publishedOrder.get(key);
                    if (slot == null && current.hasFilteredNetworks() && readExact
                            && appliedMounts.exactAmount(key).signum() == 0
                            && current.exactAmount(key).signum() == 0) return true;
                    if (slot == null || slot.key().getClass() != key.getClass()
                            || slot.key().getPrimaryKey() != key.getPrimaryKey()) return false;
                    key = slot.key();
                }
                boolean bounded = isPositiveBounded(change.before()) && isPositiveBounded(change.after());
                if (!bounded && !readExact) return false;
                // Two positive bounded amounts cannot overflow their subtraction.
                long delta = bounded ? change.after() - change.before() : Long.MIN_VALUE;
                var pending = changes.get(key);
                if (pending == null) changes.put(key, new Pending(delta));
                else pending.amount = readExact ? combineExactDelta(pending.amount, delta)
                        : Math.addExact(pending.amount, delta);
                return true;
            })) {
                InfinityRefreshTrace.count("totals.advance.changesDeclined", 1);
                return null;
            }
            for (var change : changes.entrySet()) {
                var pending = change.getValue();
                var key = change.getKey();
                long before = previousAmount(key, totals == null ? publishedOrder.get(key) : null);
                long after;
                if (readExact) {
                    boolean verified = !current.hasFilteredNetworks()
                            && boundedExactKeys != null && boundedExactKeys.contains(key);
                    after = verified ? boundedExactSum(before, pending.amount) : Long.MIN_VALUE;
                    if (after == Long.MIN_VALUE) {
                        var point = current.pointAmount(key);
                        if (point == null) {
                            InfinityRefreshTrace.decline("totals.advance.pointAmount", key);
                            return null;
                        }
                        after = point.nativeAmount();
                        pending.exact = point.exact();
                    } else {
                        pending.exact = BigInteger.valueOf(after);
                    }
                } else {
                    after = Math.addExact(before, pending.amount);
                }
                // A new or removed key can change watcher order. Boundary quantities use
                // AE2's existing collection; the separate BigInteger snapshot owns exact values.
                if (before <= 0 || after <= 0
                        || (!readExact && (!isPositiveBounded(before) || !isPositiveBounded(after)))) {
                    return null;
                }
                pending.amount = after;
            }
        } catch (ArithmeticException overflow) {
            return null;
        }
        return changes;
    }

    private void rememberExactAmounts(StorageBusReadSet<AEKey> current, Map<AEKey, Pending> changes) {
        if (!appliedMounts.hasExactAmounts() || !current.hasExactAmounts()) {
            boundedExactKeys = null;
            return;
        }
        // A native long seed can already have wrapped on ordinary mounts. A dirty row gains proof
        // only after the ordered fold (or a continuation of that proof) has committed its new total.
        for (var change : changes.entrySet()) {
            var pending = change.getValue();
            if (isPositiveBounded(pending.amount) && pending.exact != null
                    && pending.exact.equals(BigInteger.valueOf(pending.amount))) {
                if (boundedExactKeys == null) boundedExactKeys = new HashSet<>();
                boundedExactKeys.add(change.getKey());
            } else if (boundedExactKeys != null) {
                boundedExactKeys.remove(change.getKey());
            }
        }
    }

    private static long combineExactDelta(long left, long right) {
        if (left == Long.MIN_VALUE || right == Long.MIN_VALUE) return Long.MIN_VALUE;
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException overflow) {
            return Long.MIN_VALUE;
        }
    }

    /** For positive mounts an unsaturated total proves that no preceding ordered contribution saturated. */
    static long boundedExactSum(long before, long delta) {
        if (!isPositiveBounded(before) || delta == Long.MIN_VALUE) return Long.MIN_VALUE;
        if (delta >= Long.MAX_VALUE - before || delta <= -before) return Long.MIN_VALUE;
        return before + delta;
    }

    private long previousAmount(AEKey key, Slot slot) {
        return totals == null ? slot.amount : totals.get(key);
    }

    private static final class Slot {
        private final AEKey key;
        private final int index;
        private long amount;

        private Slot(AEKey key, int index, long amount) {
            this.key = key;
            this.index = index;
            this.amount = amount;
        }

        private AEKey key() { return key; }
        private int index() { return index; }
    }
    private record FluxReplacement(Object2LongOpenHashMap<AEKey> records, int index) {}
    public record Amount(AEKey key, long amount, int index) {}

    /** Accumulated delta during collection, replaced by the final amount before publication. */
    private static final class Pending {
        long amount;
        BigInteger exact;

        Pending(long delta) { this.amount = delta; }
    }

    private static boolean isStockKey(AEKey key, boolean verifiedExactSource) {
        return key.getClass() == AEItemKey.class
                || (key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag())
                || (verifiedExactSource && VerifiedChemicalKey.matchesStockKey(key));
    }

    private static boolean isPositiveBounded(long amount) {
        return amount > 0 && amount < Long.MAX_VALUE;
    }

}
