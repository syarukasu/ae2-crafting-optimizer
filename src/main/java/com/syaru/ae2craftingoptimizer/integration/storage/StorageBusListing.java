package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.access.PreciseStockFilterAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Keeps an owned subtree's private listing at the filtered bus. An unknown
 * leaf or a change to key membership/order uses the delegate's listing.
 */
public final class StorageBusListing {
    public interface PreciseProjection {
        boolean aco$tryPreciseBusListing(KeyCounter source, KeyCounter destination);

        default PreciseRead aco$openPrecisePublication() { return null; }
        default ExclusionRead aco$openExclusionPublication() { return null; }
        default boolean aco$hasEmptyFilteredPublication() { return false; }
        default MEStorage aco$defaultFilteredDelegate() { return null; }
    }

    public record PreciseRead(StorageBusListing owner, MEStorage delegate, PrecisePriorityList filter,
            BooleanSupplier isStillConfigured) {}

    public record ExclusionRead(MEStorage delegate, PrecisePriorityList filter,
            BooleanSupplier isStillConfigured) {}

    private static final class NativeFilter {
        private static final Field STOCK = stockField();

        private static Field stockField() {
            String name = PrecisePriorityList.class.getName();
            if (!StorageWatcherSparseProof.matches(PrecisePriorityList.class.getClassLoader(), Map.of(
                    name, "2565c2f2baa8c1021e348d3aae9656d19a934d16e50ed94ccdac4b290a4988ea"))
                    || !(ScopedTransformOwners.matchesPhysical(name, Set.of(), Set.of())
                        || ScopedTransformOwners.matchesSingleWovenMixin(name, PreciseAccessOwner.TYPES))) return null;
            try {
                var field = PrecisePriorityList.class.getDeclaredField("list");
                return field.getType() == KeyCounter.class && field.trySetAccessible() ? field : null;
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }
    }
    private MEStorage delegate;
    private KeyCounter listing;
    private StorageBusNetworkTotals totals;
    private ProjectedStock projectedStock;
    private FilteredBusProjection projectedView;
    private int retry;
    /** Resident cell rows for this bus's fresh listings; dropped with the delegate. */
    private ResidentInfinityRows.Cache residentRows;
    private static final class ProjectedStock {
        private List<SmallStock.Row> rows = List.of();
        private final SmallStock source = new SmallStock(this, () -> rows);
    }

    record CompositeProjection(List<AEKey> filter, CompositeStoragePublicationAccess.PreciseStock stock) {
        CompositeProjection(AEKey key, CompositeStoragePublicationAccess.PreciseStock stock) {
            this(List.of(key), stock);
        }
    }

    public static boolean hasEmptyComposite(MEStorage delegate) {
        return delegate != null && delegate.getClass() == appeng.me.storage.CompositeStorage.class
                && delegate instanceof CompositeStoragePublicationAccess composite
                && FreshListing.OWNERS.get(delegate.getClass()) && composite.aco$orderedcompletelyEmpty();
    }

    static CompositeProjection observeComposite(MEStorage delegate, PrecisePriorityList filter) {
        return observeComposite(delegate, filter, false);
    }

    private static CompositeProjection observeComposite(MEStorage delegate, PrecisePriorityList filter,
            boolean nativeCounterOnly) {
        if (delegate.getClass() != appeng.me.storage.CompositeStorage.class
                || !(delegate instanceof CompositeStoragePublicationAccess composite)
                || !FreshListing.OWNERS.get(delegate.getClass())) return null;
        var keys = projectedKeys(filter);
        if (keys == null) return null;
        if (!nativeCounterOnly) {
            // The composite native facade cannot attest a BigInteger chemical total.
            for (var key : keys) if (!StorageBusNetworkTotals.plainPreciseKey(key)) return null;
        }
        var current = composite.aco$observePreciseStock(keys);
        return current == null || !current.stillPublished().getAsBoolean()
                ? null : new CompositeProjection(keys, current);
    }

    public static boolean writeComposite(MEStorage delegate, PrecisePriorityList filter, KeyCounter target) {
        if (target.getClass() != KeyCounter.class || isFilterCounter(target, filter)) return false;
        var current = observeComposite(delegate, filter, true);
        if (current == null || !sameProjectedKeys(filter, current.filter())
                || !current.stock().stillPublished().getAsBoolean()) return false;
        var rows = current.stock().rows();
        if (rows.isEmpty()) return true;
        var transfer = StorageBusRowTransfer.forTarget(target);
        if (transfer == null) return false;
        // A native add may call a foreign durability hook that changes the whitelist
        // before the original scan visits its next row. Only commit no-callback writes.
        if (rows.size() == 1) {
            var row = rows.get(0);
            if (transfer.tryTransferFresh(row.key(), row.amount())) return true;
            return transfer.tryTransferPreciseRows(List.of(new StorageBusNetworkTotals.Amount(row.key(), row.amount(), 0)));
        }
        var projected = new ArrayList<StorageBusNetworkTotals.Amount>(rows.size());
        for (var row : rows) projected.add(new StorageBusNetworkTotals.Amount(row.key(), row.amount(), projected.size()));
        return transfer.tryTransferPreciseRows(projected);
    }

    /** Replays only the attested visible rows at the native filter site. */
    public KeyCounter writeCachedFilter(MEStorage current, PrecisePriorityList filter, KeyCounter target,
            KeyCounter emptyListing) {
        var cached = projectedView;
        if (current != delegate || cached == null || !sameProjectedKeys(filter, cached.filter())
                || isFilterCounter(target, filter)) return null;
        var transfer = StorageBusRowTransfer.forTarget(target);
        if (transfer == null) return null;
        var observed = InfinityStorageReadSet.observeMixed(current, cached.filter());
        if (observed == null) return null;
        var advanced = cached.advance(observed);
        if (advanced == null || projectedView != cached || !sameProjectedKeys(filter, cached.filter())
                || !observed.stayedPublished()) return null;
        if (transfer.tryTransferPreciseRows(advanced.rows())) {
            projectedView = advanced;
            return emptyListing;
        }
        if (retry != 0 || advanced.rows().size() != 1) return null;
        // A direct transfer can decline before mutation when the destination cannot accept
        // a raw add. The native filter can consume this one-row private listing immediately.
        var listing = new KeyCounter();
        var privateTransfer = StorageBusRowTransfer.forTarget(listing);
        if (privateTransfer == null || !privateTransfer.tryTransferPreciseRows(advanced.rows())
                || projectedView != cached || !sameProjectedKeys(filter, cached.filter())
                || !observed.stayedPublished()) return null;
        projectedView = advanced;
        return listing;
    }

    private static boolean isFilterCounter(KeyCounter target, PrecisePriorityList filter) {
        return (Object) target instanceof FilteredStockMerge.Counter counter
                && counter.aco$storageGroups() == filterGroups(filter);
    }

    boolean publishComposite(PreciseRead read, CompositeProjection current, StorageBusReadSet<AEKey> destination) {
        if (read.owner() != this) return false;
        var stock = current.stock();
        BooleanSupplier valid = () -> read.isStillConfigured().getAsBoolean()
                && sameProjectedKeys(read.filter(), current.filter()) && stock.stillPublished().getAsBoolean();
        if (!valid.getAsBoolean()) return false;
        bindDelegate(read.delegate());
        return publishProjected(stock.rows(), valid, destination);
    }

    boolean observePrecise(PreciseRead read, StorageBusReadSet<AEKey> child, StorageBusReadSet<AEKey> destination) {
        if (read.owner() != this || !read.isStillConfigured().getAsBoolean() || !child.stayedPublished()) return false;
        FilteredBusProjection view;
        List<AEKey> emptyFilter = null;
        if (!canObserve(read.delegate()) || InfinityStorageReadSet.provesEmptyProjection(child)) {
            var filter = projectedKeys(read.filter());
            if (filter != null && InfinityStorageReadSet.provesEmptyProjection(child, filter)) emptyFilter = filter;
        }
        boolean empty = emptyFilter != null;
        if (empty) {
            bindDelegate(read.delegate());
            view = new FilteredBusProjection(child, List.copyOf(emptyFilter), List.of());
        } else {
            if (!canObserve(read.delegate())) return false;
            view = projectedView != null && sameProjectedKeys(read.filter(), projectedView.filter())
                    ? projectedView.advance(child) : null;
        }
        if (view == null && !child.projectionOnly()) view = projectNativeRows(read.filter(), child);
        if (view == null) return false;

        var rows = new ArrayList<SmallStock.Row>(view.rows().size());
        for (var entry : view.rows()) {
            var row = SmallStock.row(entry.key(), entry.amount());
            if (row == null) return false;
            rows.add(row);
        }
        List<AEKey> filter = view.filter();
        if (!child.stayedPublished() || !read.isStillConfigured().getAsBoolean()
                || !sameProjectedKeys(read.filter(), filter)) return false;

        if (!publishProjected(rows, () -> read.isStillConfigured().getAsBoolean()
                && sameProjectedKeys(read.filter(), filter) && child.stayedPublished(), destination)) return false;
        if (empty && InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("bus.emptyProjection", 1);
        projectedView = view;
        return true;
    }

    private boolean publishProjected(List<SmallStock.Row> rows, BooleanSupplier valid,
            StorageBusReadSet<AEKey> destination) {
        if (projectedStock == null) projectedStock = new ProjectedStock();
        var stock = projectedStock;
        stock.rows = List.copyOf(rows);
        var captured = stock.source.capture(owner -> owner == stock);
        if (captured == null) return false;
        return destination.addNativeExact(stock.source.journal(), captured::amount,
                () -> projectedStock == stock && valid.getAsBoolean() && captured.validate());
    }

    private FilteredBusProjection projectNativeRows(PrecisePriorityList partition, StorageBusReadSet<AEKey> child) {
        var filter = projectedKeys(partition);
        if (filter == null || totals == null || !totals.advanceBusListing(child, listing)) return null;
        var projected = new ArrayList<StorageBusNetworkTotals.Amount>(filter.size());
        for (var key : filter) {
            if (!totals.canProjectBusFilter(key)) return null;
            var row = totals.preciseRow(listing, key);
            if (row != null) projected.add(row);
        }
        projected.sort(Comparator.comparingInt(StorageBusNetworkTotals.Amount::index));
        return new FilteredBusProjection(child, List.copyOf(filter), List.copyOf(projected));
    }

    boolean canObserve(MEStorage current) {
        return current == delegate && (projectedView != null || listing != null && totals != null);
    }

    private static FilteredBusProjection seedVisibleRows(PrecisePriorityList partition,
            StorageBusReadSet<AEKey> observed, KeyCounter nativeListing) {
        var filter = projectedKeys(partition);
        if (filter == null || !observed.hasExactAmounts()
                || !((Object) nativeListing instanceof FilteredStockMerge.Counter access)) return null;
        var groups = access.aco$storageGroups();
        if (groups == null || groups.getClass() != Reference2ObjectOpenHashMap.class) return null;
        var wanted = new java.util.IdentityHashMap<Object, AEKey>();
        for (var key : filter) {
            Object primary = key.getPrimaryKey();
            Object group = groups.get(primary);
            if (group != null && !FilteredStockMerge.isNativeRecord(group instanceof FilteredStockMerge.Group nativeGroup
                    ? nativeGroup.aco$plainListingRecords() : null)) return null;
            wanted.put(primary, key);
        }
        var rows = new ArrayList<StorageBusNetworkTotals.Amount>(wanted.size());
        int index = 0;
        for (var entry : nativeListing) {
            var key = entry.getKey();
            if (observed.excludesKey(key)) {
                index++;
                continue;
            }
            if (!FilteredBusProjection.knownKey(key)) return null;
            var match = wanted.get(key.getPrimaryKey());
            if (match != null && match.getClass() == key.getClass() && match.equals(key)) {
                if (entry.getLongValue() <= 0) return null;
                rows.add(new StorageBusNetworkTotals.Amount(key, entry.getLongValue(), index));
            }
            index++;
        }
        return observed.stayedPublished() && sameProjectedKeys(partition, filter)
                ? new FilteredBusProjection(observed, List.copyOf(filter), List.copyOf(rows)) : null;
    }

    private static List<AEKey> projectedKeys(PrecisePriorityList partition) {
        var groups = filterGroups(partition);
        if (groups == null || groups.isEmpty() || groups.size() > 32) return null;
        var keys = new ArrayList<AEKey>(groups.size());
        for (var group : groups.values()) {
            var key = singlePositiveFilterKey(group, true);
            if (key == null || groups.get(key.getPrimaryKey()) != group) return null;
            keys.add(key);
        }
        return keys;
    }

    static List<AEKey> projectionKeys(PrecisePriorityList partition) {
        var keys = projectedKeys(partition);
        return keys == null ? List.of() : keys;
    }

    // A blacklist is a set of exact, positive native rows. It can contain multiple variants
    // per primary key, and an empty blacklist permits every row.
    static List<AEKey> exclusionKeys(PrecisePriorityList partition) {
        var groups = filterGroups(partition);
        if (groups == null) {
            boolean knownFilter = partition instanceof PreciseStockFilterAccess
                    ? PreciseAccessOwner.VERIFIED : NativeFilter.STOCK != null;
            InfinityRefreshTrace.count(knownFilter ? "bus.exclusion.counter" : "bus.exclusion.filterOwner", 1);
            return null;
        }
        var keys = new ArrayList<AEKey>(groups.size());
        for (var entry : groups.entrySet()) {
            if (!(entry.getValue() instanceof FilteredStockMerge.Group group)) {
                InfinityRefreshTrace.decline("bus.exclusion.groupOwner", entry.getValue());
                return null;
            }
            var nativeRecords = group.aco$plainListingRecords();
            if (!FilteredStockMerge.isNativeRecord(nativeRecords)
                    || !(nativeRecords instanceof Object2LongOpenHashMap<?> records)
                    || records.defaultReturnValue() != 0) {
                InfinityRefreshTrace.decline("bus.exclusion.recordsOwner", nativeRecords);
                return null;
            }
            for (var row : records.object2LongEntrySet()) {
                if (row.getLongValue() <= 0) continue;
                if (!(row.getKey() instanceof AEKey key) || !CompositeStockLayout.hasPureFilterLookup(key)
                        || key.getPrimaryKey() != entry.getKey()) {
                    InfinityRefreshTrace.decline("bus.exclusion.keyOwner", row.getKey());
                    return null;
                }
                keys.add(key);
            }
        }
        return List.copyOf(keys);
    }

    static boolean sameProjectedKeys(PrecisePriorityList partition, List<AEKey> keys) {
        var groups = filterGroups(partition);
        if (groups == null || groups.size() != keys.size()) return false;
        for (var key : keys) {
            if (singlePositiveFilterKey(groups.get(key.getPrimaryKey()), true) != key) return false;
        }
        return true;
    }

    private static Map<Object, ?> filterGroups(PrecisePriorityList partition) {
        var counter = filterCounter(partition);
        if (counter == null) return null;
        try {
            var groups = ((FilteredStockMerge.Counter) (Object) counter).aco$storageGroups();
            return groups != null && groups.getClass() == Reference2ObjectOpenHashMap.class ? groups : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** The filter's own native counter; null when the pinned layout is unavailable. */
    private static KeyCounter filterCounter(PrecisePriorityList partition) {
        if (partition == null || partition.getClass() != PrecisePriorityList.class) return null;
        try {
            KeyCounter counter;
            if (partition instanceof PreciseStockFilterAccess accessor) {
                if (!PreciseAccessOwner.VERIFIED) return null;
                counter = accessor.aco$getFilterCounter();
            } else {
                var field = NativeFilter.STOCK;
                if (field == null) return null;
                counter = (KeyCounter) field.get(partition);
            }
            return counter != null && counter.getClass() == KeyCounter.class
                    && (Object) counter instanceof FilteredStockMerge.Counter ? counter : null;
        } catch (IllegalAccessException | RuntimeException unavailable) {
            return null;
        }
    }

    private static final class PreciseAccessOwner {
        private static final String ACCESS = "ae2_crafting_optimizer.mixins.json:PreciseStockFilterAccessor";
        private static final String TYPES = "ae2_crafting_optimizer.mixins.json:NativeBusFilterTypesMixin";
        private static final String TARGET = PrecisePriorityList.class.getName();
        // The type metadata mixin only adds its own fields and methods. It does not change list, isListed or getItems.
        private static final boolean VERIFIED = StorageWatcherSparseProof.matches(PrecisePriorityList.class.getClassLoader(),
                Map.of(TARGET, "2565c2f2baa8c1021e348d3aae9656d19a934d16e50ed94ccdac4b290a4988ea"))
                && (ScopedTransformOwners.matchesSingleWovenMixin(TARGET, ACCESS)
                    || ScopedTransformOwners.matchesExactWovenMixins(TARGET, Set.of(ACCESS, TYPES)));
    }

    public boolean tryPrecise(KeyCounter source, KeyCounter destination, PrecisePriorityList partition) {
        if (source == destination || source != listing || totals == null || !totals.hasPreciseOrder(source)) {
            return false;
        }
        var counter = filterCounter(partition);
        if (counter == null || counter == destination || counter == source) return false;
        var groups = ((FilteredStockMerge.Counter) (Object) counter).aco$storageGroups();
        if (groups.size() == 1) return trySoleGroup(source, destination, groups.values().iterator().next());
        // Larger filters still use the complete native loop. This branch only saves a larger stock scan.
        if (groups.isEmpty() || groups.size() > 32 || totals.publishedSize() <= groups.size()) return false;
        var rows = new ArrayList<StorageBusNetworkTotals.Amount>(groups.size());
        for (var group : groups.values()) {
            var key = singlePositiveFilterKey(group);
            if (key == null || !totals.canProjectPrecise(key)) return false;
            var row = totals.preciseRow(source, key);
            if (row != null) rows.add(row);
        }
        if (rows.isEmpty()) return true;
        rows.sort(Comparator.comparingInt(StorageBusNetworkTotals.Amount::index));
        var transfer = StorageBusRowTransfer.forTarget(destination);
        return transfer != null && transfer.tryTransferPreciseRows(rows);
    }

    private boolean trySoleGroup(KeyCounter source, KeyCounter destination, Object group) {
        AEKey filterKey = singlePositiveFilterKey(group);
        if (filterKey == null || !totals.canProjectPrecise(filterKey)) return false;
        var stored = totals.preciseRepresentative(filterKey);
        if (stored == null) return true;
        var transfer = StorageBusRowTransfer.forTarget(destination);
        return transfer != null && transfer.tryTransferFresh(stored, source.get(stored));
    }

    private static AEKey singlePositiveFilterKey(Object candidate) {
        return singlePositiveFilterKey(candidate, false);
    }

    private static AEKey singlePositiveFilterKey(Object candidate, boolean allowChemical) {
        if (!(candidate instanceof FilteredStockMerge.Group group)
                || !(group.aco$plainListingRecords() instanceof Object2LongOpenHashMap<?> records)
                || !records.getClass().getName().equals("appeng.api.stacks.AEKey2LongMap$OpenHashMap")
                || records.getClass().getSuperclass() != Object2LongOpenHashMap.class
                || records.defaultReturnValue() != 0 || records.size() != 1) return null;
        var entry = records.object2LongEntrySet().iterator().next();
        return entry.getLongValue() > 0 && entry.getKey() instanceof AEKey key
                && (StorageBusNetworkTotals.plainPreciseKey(key) || allowChemical && VerifiedChemicalKey.matches(key))
                ? key : null;
    }

    public KeyCounter read(MEStorage current, PrecisePriorityList seedFilter) {
        if (!NativeStockCounterAccess.hasPinnedOpenHashTable() || !FilteredStockMerge.nativeOwners()
                || !FreshListing.OWNERS.get(current.getClass())) {
            return current.getAvailableStacks();
        }
        bindDelegate(current);
        if (retry > 0) {
            retry--;
            InfinityRefreshTrace.count("bus.fresh.retry", 1);
            return freshListing(current);
        }

        var filter = projectionKeys(seedFilter);
        var observed = InfinityStorageReadSet.observeMixed(current, filter);
        if (observed != null && projectedView == null && seedFilter != null
                && InfinityStorageReadSet.provesEmptyProjection(observed, filter)
                && sameProjectedKeys(seedFilter, filter)) {
            projectedView = new FilteredBusProjection(observed, filter, List.of());
            if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("bus.emptyProjection", 1);
            return new KeyCounter();
        }
        if (observed != null && seedFilter != null && projectedView != null
                && sameProjectedKeys(seedFilter, projectedView.filter())) {
            boolean single = projectedView.filter().size() == 1;
            var advanced = projectedView.advance(observed);
            // A multi-key filter with at most one visible row has no row order to preserve.
            if (advanced != null && (single || advanced.rows().size() <= 1
                    && sameProjectedKeys(seedFilter, advanced.filter()) && observed.stayedPublished())) {
                projectedView = advanced;
                return visibleRows(advanced);
            }
        }

        if (observed != null && !observed.projectionOnly() && totals != null && totals.advanceBusListing(observed, listing)) {
            return listing;
        }
        if (InfinityRefreshTrace.TICKS > 0) {
            InfinityRefreshTrace.count(observed == null ? "bus.fresh.noReadSet"
                    : observed.projectionOnly() ? "bus.fresh.projectionOnly"
                    : totals == null ? "bus.fresh.noTotals" : "bus.fresh.advanceDeclined", 1);
        }
        listing = null;
        totals = null;
        projectedStock = null;
        projectedView = null;
        // FreshListing.OWNERS has certified MEStorage's default no-arg body for this owner.
        var nativeListing = freshListing(current);
        if (observed != null && observed.stayedPublished() && nativeListing.getClass() == KeyCounter.class) {
            if (seedFilter != null) projectedView = seedVisibleRows(seedFilter, observed, nativeListing);
            if (!observed.projectionOnly()) {
                var ranks = StableVariantRanks.capture(nativeListing);
                if (ranks.isValid()) {
                    var prepared = StorageBusNetworkTotals.captureBusListing(nativeListing, observed, ranks);
                    if (prepared != null && observed.stayedPublished()) {
                        listing = nativeListing;
                        totals = prepared;
                    }
                }
            }
        }
        // Unrecognized subtrees still execute their full reads at the original call site.
        if (totals == null && projectedView == null) {
            retry = 15;
            if (InfinityRefreshTrace.TICKS > 0) {
                InfinityRefreshTrace.count(observed == null ? "bus.armRetry.noReadSet"
                        : observed.projectionOnly() ? "bus.armRetry.projectionOnly" : "bus.armRetry.captureDeclined", 1);
            }
        }
        return nativeListing;
    }

    private void bindDelegate(MEStorage current) {
        if (current == delegate) return;
        delegate = current;
        listing = null;
        totals = null;
        projectedStock = null;
        projectedView = null;
        retry = 0;
        residentRows = null;
    }

    private static KeyCounter visibleRows(FilteredBusProjection view) {
        var visible = new KeyCounter();
        for (var row : view.rows()) visible.add(row.key(), row.amount());
        return visible;
    }

    private KeyCounter freshListing(MEStorage current) {
        if (!OrderedExecutionFeatures.storage() || InfinitySourceRows.ENABLED) return current.getAvailableStacks();
        // Same body as the default: one new counter, then the argument delegate once, in order.
        var fresh = new KeyCounter();
        if (residentRows == null) residentRows = new ResidentInfinityRows.Cache(false);
        residentRows.collectFresh(current, fresh);
        return fresh;
    }

    private static final class FreshListing {
        private static final String API = MEStorage.class.getName();
        private static final boolean PINNED = StorageWatcherSparseProof.matches(MEStorage.class.getClassLoader(),
                Map.of(API, "b9ae84633bb714f9a224ed073555b0826670c13e2ed58bf8ea6dec91838d9fd5"))
                && ScopedTransformOwners.matchesPhysical(API, Set.of(), Set.of());
        private static final ClassValue<Boolean> OWNERS = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                return PINNED && type.getClassLoader() == MEStorage.class.getClassLoader()
                        && InheritedListing.usesExactDefaultResult(type, MEStorage.class, "getAvailableStacks", KeyCounter.class);
            }
        };
    }
}
