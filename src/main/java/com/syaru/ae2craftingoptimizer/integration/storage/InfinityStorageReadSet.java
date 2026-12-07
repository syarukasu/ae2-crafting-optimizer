package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.cells.BasicCellInventory;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.access.ExtendedAePlusBigIntegerCellInventoryAccess;
import com.syaru.ae2craftingoptimizer.access.NetworkStorageMountsAccess;
import com.syaru.ae2craftingoptimizer.api.contract.ExactCountLimits;
import com.syaru.ae2craftingoptimizer.engine.BigKeyCounterSidecars;
import com.syaru.ae2craftingoptimizer.integration.MekanismIngressProfile;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.spongepowered.asm.mixin.Mixins;

/** Read proof for networks whose mounted stock and recursive empty reads have known owners. */
public final class InfinityStorageReadSet {
    private static final ExactCountLimits COUNT_LIMITS = ExactCountLimits.defaults();
    private static final boolean ENABLED = Boolean.getBoolean("aco.measure.infinityStockOwner");
    private static final boolean COLD_FILTERED_PUBLICATION =
            !Boolean.getBoolean("aco.measure.disableColdFilteredPublication");
    private static final String CELL = "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory";
    private static final String TRACKING = "net.oktawia.crazyae2addons.tracking.TrackingMEStorage";
    private static final String CRAFTING_SINK = "appeng.me.service.helpers.CraftingServiceStorage$1";
    private static final String STORAGE_BUS = "appeng.parts.storagebus.StorageBusPart$StorageBusInventory";
    private static final int MAX_DELEGATE_DEPTH = 16;
    private static final CompositeStoragePublication<AEKey> EMPTY = emptyPublication();
    private static final ClassValue<Optional<RegistryFields>> REGISTRY = new ClassValue<>() {
        @Override
        protected Optional<RegistryFields> computeValue(Class<?> cellType) {
            try {
                var loader = cellType.getClassLoader();
                var manager = Class.forName("com.extendedae_plus.util.storage.InfinityStorageManager", false, loader);
                var data = Class.forName("com.extendedae_plus.util.storage.InfinityDataStorage", false, loader);
                var mod = Class.forName("com.extendedae_plus.ExtendedAEPlus", false, loader);
                var instance = mod.getField("STORAGE_INSTANCE");
                var cells = manager.getDeclaredField("cells");
                if (instance.getType() != manager || !cells.trySetAccessible()) return Optional.empty();
                return Optional.of(new RegistryFields(instance, cells, data, data.getField("amounts")));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return Optional.empty();
            }
        }
    };

    private InfinityStorageReadSet() {}

    static boolean provesEmptyProjection(StorageBusReadSet<AEKey> set) {
        return COLD_FILTERED_PUBLICATION && set.hasOnlySource(EMPTY);
    }

    /** A cold filter need not enumerate a populated subtree if every selected row is absent. */
    static boolean provesEmptyProjection(StorageBusReadSet<AEKey> set, List<AEKey> selected) {
        if (!COLD_FILTERED_PUBLICATION || selected.isEmpty() || !set.hasExactAmounts()) return false;
        if (provesEmptyProjection(set)) return set.stayedPublished();
        for (var key : selected) {
            if (!StorageBusNetworkTotals.plainPreciseKey(key)) return false;
            var amount = set.pointAmount(key);
            if (amount == null || amount.exact() == null || amount.exact().signum() != 0) return false;
        }
        return set.stayedPublished();
    }

    public static boolean enabled() { return ENABLED || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage(); }

    /** Exact contributions for a selected planning domain, at this mount's native visit position. */
    public static BigKeyCounterSidecars.Snapshot selectInfinityAmounts(MEStorage mount, List<AEKey> keys) {
        if (!enabled()) return null;
        try {
            MEStorage cell = mount;
            if (mount.getClass() == DriveWatcher.class && mount instanceof StorageBusPublicationAccess wrapper
                    && hasOwnedWrapperReads(mount.getClass())) {
                cell = wrapper.aco$unfilteredPublicationDelegate();
            }
            if (!(cell instanceof ExtendedAePlusBigIntegerCellInventoryAccess access)
                    || !cell.getClass().getName().equals(CELL) || !OrderedStockOwners.nativeRead(cell.getClass())) {
                return null;
            }
            var registry = REGISTRY.get(cell.getClass()).orElse(null);
            var owner = registry == null ? null : registry.existingOwner(access);
            if (owner == null) return null;
            COUNT_LIMITS.validateKeyCount(owner.size());
            var amounts = owner.readSelected(keys);
            if (amounts == null || registry.existingOwner(access) != owner
                    || mount != cell && ((StorageBusPublicationAccess) mount).aco$unfilteredPublicationDelegate() != cell) {
                return null;
            }
            amounts.values().forEach(COUNT_LIMITS::validateNonNegative);
            return new BigKeyCounterSidecars.Snapshot(amounts, true);
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    static boolean isSmall(Object value) { return value instanceof SmallStockEndpoint && OrderedStockOwners.knownSmallOwner(value.getClass()); }

    static boolean appendSmall(StorageBusReadSet<AEKey> set, Object v) {
      try {
        if (!com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() || !(v instanceof SmallStockEndpoint e) || !OrderedStockOwners.knownSmallOwner(v.getClass())) return false;
        if (e.aco$appendTrackedStock(set)) return true;
        SmallStock tracker = e.aco$orderedstock();
        if (tracker == null) return false;
        SmallStock.Snapshot s = tracker.capture(o -> o == v && OrderedStockOwners.knownSmallOwner(o.getClass()));
        if (s == null) return false;
        return set.addNativeExact(tracker.journal(), s::amount, s::validate);
      } catch (RuntimeException | LinkageError x) {
        return false;
      }
    }

    static StorageBusReadSet<AEKey> observeMixed(MEStorage root) {
        return observeMixed(root, List.of());
    }

    static StorageBusReadSet<AEKey> observeMixed(MEStorage root, List<AEKey> projectedKeys) {
        return observeMixed(root, projectedKeys, false);
    }

    private static StorageBusReadSet<AEKey> observeMixed(MEStorage root, List<AEKey> projectedKeys, boolean publishLiveFlux) {
        if (!com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() || root == null) return null;
        try {
            return observeMixed(root, new IdentityHashMap<>(), 0, projectedKeys, publishLiveFlux);
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static StorageBusReadSet<AEKey> observeMixed(MEStorage root,
            IdentityHashMap<NetworkStorage, Boolean> path, int depth, List<AEKey> projectedKeys, boolean publishLiveFlux) {
        OrderedMounts leaves = new OrderedMounts(projectedKeys, publishLiveFlux);
        if (!collect(root, leaves, path, depth, true)) return null;
        if (leaves.isEmpty() && projectedKeys.isEmpty()) {
            // Only a nested, exact native NetworkStorage whose every mount was consumed by an
            // owned empty/self-loop proof may publish the zero row. Root reads keep returning null.
            String reason = depth == 0 ? "mixed.emptyRoot"
                    : root.getClass() != NetworkStorage.class ? "mixed.emptyForeign"
                    : !leaves.layoutObserved ? "mixed.emptyLayout"
                    : leaves.chargedFlux != null ? "mixed.emptyFlux"
                    : !leaves.stillValid() ? "mixed.emptyGuard"
                    : null;
            if (reason != null) {
                if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count(reason, 1);
                return null;
            }
            if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("mixed.emptyNested", 1);
        }
        StorageBusReadSet<AEKey> result = new StorageBusReadSet<>();
        result.requirePublishedTarget();
        if (leaves.excludedKeyType != null) {
            result.restrictTo(projectedKeys, leaves.excludedKeyType, leaves.excludedMounts);
        }
        result.guard(leaves::stillValid);
        // All mounts in this filtered subtree are proven empty or disjoint from the
        // requested keys. Publish zero with the same layout and exclusion guards.
        if (leaves.isEmpty() && !result.addExact(EMPTY, key -> BigInteger.ZERO)) return null;
        for (int i = 0; i < leaves.size(); i++) {
            var filteredNetwork = leaves.filteredNetworks == null ? null : leaves.filteredNetworks.get(i);
            if (filteredNetwork != null) {
                var excluded = leaves.filteredExclusions == null ? null : leaves.filteredExclusions.get(i);
                if (!result.addFilteredNetwork(filteredNetwork, excluded == null ? List.of() : excluded)) return null;
                continue;
            }
            var projected = leaves.projections == null ? null : leaves.projections.get(i);
            if (projected != null) {
                var read = projected.read();
                if (projected.composite() != null) {
                    if (!read.owner().publishComposite(read, projected.composite(), result)) return null;
                } else if (!read.owner().observePrecise(read, projected.child(), result)) return null;
                continue;
            }
            MEStorage leaf = leaves.get(i);
            if (leaf.getClass() == BasicCellInventory.class && leaf instanceof BasicCellPublicationAccess cell) {
                if (!OrderedStockOwners.nativeRead(leaf.getClass()) || !cell.aco$appendBasicCellStock(result)) {
                    InfinityRefreshTrace.decline("mixed.basicCellPublication", leaf);
                    return null;
                }
                continue;
            }
            if (leaf.getClass() == appeng.me.storage.CompositeStorage.class && (Object) leaf instanceof CompositeStoragePublicationAccess a) {
                if (!OrderedStockOwners.nativeRead(leaf.getClass())) {
                    InfinityRefreshTrace.decline("mixed.compositeOwner", leaf);
                    return null;
                }
                var source = a.aco$subscribeToStoragePublication();
                if (a.aco$orderedcompletelyEmpty()) {
                    if (source == null || !result.addNativeExact(source, key -> BigInteger.ZERO,
                            a::aco$orderedcompletelyEmpty)) return null;
                } else if (!a.aco$appendOrderedStock(result)) {
                    InfinityRefreshTrace.decline("mixed.compositePublication", leaf);
                    return null;
                }
                continue;
            }
            if (isSmall(leaf)) {
                if (!appendSmall(result, leaf)) {
                    InfinityRefreshTrace.decline("mixed.smallPublication", leaf);
                    return null;
                }
                continue;
            }
            var registry = REGISTRY.get(leaf.getClass()).orElse(null);
            if (registry == null
                    || !(leaf instanceof ExtendedAePlusBigIntegerCellInventoryAccess access)) {
                InfinityRefreshTrace.decline("mixed.infinityRegistryAccess", leaf);
                return null;
            }
            if (!OrderedStockOwners.nativeRead(leaf.getClass())) {
                InfinityRefreshTrace.decline("mixed.infinityListingOwner", leaf);
                return null;
            }
            var owner = registry.existingOwner(access);
            if (owner == null) {
                InfinityRefreshTrace.decline("mixed.infinityCellOwner", leaf);
                return null;
            }
            if (!registry.addOwnerObservation(access, owner, result, true)) {
                InfinityRefreshTrace.decline("mixed.infinityJournal", leaf);
                return null;
            }
        }
        if (leaves.chargedFlux != null) {
            if (result.liveFlux() != null) return null;
            var flux = FluxCellListing.forCell(leaves.chargedFlux).readPositive(leaves.chargedFlux);
            // The published FE row has exactly one owner. A folded zero from a known positive
            // mount is impossible: exactAmount declines native wrap and unknown contributions.
            if (flux == null || !result.hasExactAmounts() || result.exactAmount(flux.key()).signum() != 0) return null;
            result.setLiveFlux(flux);
        }
        var liveFlux = result.liveFlux();
        if (liveFlux != null && result.exactJournalAmount(liveFlux.key()).signum() != 0) return null;
        return result;
    }

    private static final class OrderedMounts extends ArrayList<MEStorage> {
        private final List<BooleanSupplier> guards = new ArrayList<>();
        private final List<AEKey> projectedKeys;
        private final boolean publishLiveFlux;
        private final List<StorageBusReadSet.ExcludedMount> excludedMounts = new ArrayList<>();
        private HashMap<Integer, ProjectedMount> projections;
        private HashMap<Integer, StorageBusReadSet<AEKey>> filteredNetworks;
        private HashMap<Integer, List<AEKey>> filteredExclusions;
        private Class<?> excludedKeyType;
        private MEStorage chargedFlux;
        private boolean layoutObserved;

        OrderedMounts(List<AEKey> projectedKeys, boolean publishLiveFlux) {
            this.projectedKeys = projectedKeys;
            this.publishLiveFlux = publishLiveFlux;
        }

        boolean includeFlux(MEStorage cell) {
            var proof = FluxCellListing.forCell(cell);
            if (proof == null) return false;
            if (!projectedKeys.isEmpty() && projectedKeys.stream().allMatch(proof::disjoint)) {
                if (projectedKeys.size() > 1) {
                    // Energy cannot become visible, but inserting its primary group can
                    // change the relative order of the selected rows in the fresh listing.
                    var present = proof.presence(cell);
                    if (present == null) return false;
                    excludedMounts.add(new StorageBusReadSet.ExcludedMount(cell, size(), present));
                    guards.add(() -> present.equals(proof.presence(cell)));
                }
                excludedKeyType = proof.fluxKey();
                return true;
            }
            if (proof.empty(cell)) {
                guards.add(() -> proof.empty(cell));
                return true;
            }
            if (publishLiveFlux && chargedFlux == null) {
                chargedFlux = cell;
                return true;
            }
            return false;
        }

        boolean includeFilteredBus(MEStorage bus, IdentityHashMap<NetworkStorage, Boolean> path, int depth) {
            if (!StorageBusRowTransfer.ownsFilter(bus.getClass())
                    || !(bus instanceof StorageBusListing.PreciseProjection filter)) {
                return InfinityRefreshTrace.decline("mixed.busOwner", bus);
            }
            if (filter.aco$hasEmptyFilteredPublication()) {
                guards.add(filter::aco$hasEmptyFilteredPublication);
                return true;
            }
            var unpartitioned = filter.aco$defaultFilteredDelegate();
            if (unpartitioned != null && unpartitioned.getClass() == appeng.me.storage.CompositeStorage.class) {
                // The stock read set uses the composite's native front-buffer quantities.
                // The parent still seeds its final key identities and order from a native read.
                guards.add(() -> filter.aco$defaultFilteredDelegate() == unpartitioned);
                if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("bus.defaultComposite", 1);
                return collect(unpartitioned, this, path, depth + 1, true);
            }
            if (unpartitioned != null && unpartitioned.getClass() == NetworkStorage.class) {
                var nested = observeMixed(unpartitioned, path, depth + 1, projectedKeys, publishLiveFlux);
                if (nested == null || nested.projectionOnly()) {
                    return InfinityRefreshTrace.decline("mixed.defaultNetworkProof", unpartitioned);
                }
                if (filteredNetworks == null) filteredNetworks = new HashMap<>();
                filteredNetworks.put(size(), nested);
                guards.add(() -> filter.aco$defaultFilteredDelegate() == unpartitioned);
                if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("bus.defaultNetwork", 1);
                return add(bus);
            }
            var excluded = filter.aco$openExclusionPublication();
            if (excluded != null) {
                var keys = StorageBusListing.exclusionKeys(excluded.filter());
                if (keys == null) {
                    return InfinityRefreshTrace.decline("mixed.busExclusionKeys", bus);
                }
                var nested = observeMixed(excluded.delegate(), path, depth + 1, List.of(), false);
                if (nested == null) return InfinityRefreshTrace.decline("mixed.busExclusionOwner", excluded.delegate());
                if (filteredNetworks == null) filteredNetworks = new HashMap<>();
                if (filteredExclusions == null) filteredExclusions = new HashMap<>();
                filteredNetworks.put(size(), nested);
                filteredExclusions.put(size(), keys);
                guards.add(() -> excluded.isStillConfigured().getAsBoolean()
                        && keys.equals(StorageBusListing.exclusionKeys(excluded.filter())));
                if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("bus.preciseExclusion", 1);
                return add(bus);
            }
            var read = filter.aco$openPrecisePublication();
            if (read == null) return InfinityRefreshTrace.decline("mixed.busFilter", bus);
            var composite = StorageBusListing.observeComposite(read.delegate(), read.filter());
            StorageBusReadSet<AEKey> child = null;
            if (composite == null) {
                boolean seeded = read.owner().canObserve(read.delegate());
                if (!seeded && !COLD_FILTERED_PUBLICATION) {
                    return InfinityRefreshTrace.decline("mixed.busUnseeded", read.delegate());
                }
                var keys = StorageBusListing.projectionKeys(read.filter());
                if (!seeded && keys.isEmpty()) return InfinityRefreshTrace.decline("mixed.busNonPrecise", read.delegate());
                child = observeMixed(read.delegate(), path, depth + 1, keys, false);
                if (child == null || !seeded && !provesEmptyProjection(child, keys)) {
                    return InfinityRefreshTrace.decline("mixed.busChildProof", read.delegate());
                }
            }
            if (projections == null) projections = new HashMap<>();
            projections.put(size(), new ProjectedMount(read, child, composite));
            return add(bus);
        }

        boolean observeLayout(NetworkStorageMountsAccess owner, NavigableMap<Integer, List<MEStorage>> priorities) {
            var layout = owner instanceof OrderedMountLayout.Owner cached
                    ? cached.aco$orderedMountLayout(priorities)
                    : OrderedMountLayout.capture(priorities);
            if (layout == null) return false;
            guards.add(() -> !owner.aco$areMountsInUse() && layout.matches(owner.aco$getPriorityInventory()));
            layoutObserved = true;
            return true;
        }

        boolean includeEmptySelfBus(NetworkStorage parent, MEStorage child) {
            if (!readsOwnGrid(parent, child)) return false;
            // The native parent sets mountsInUse for the entire loop. This plan is accepted
            // only after every other contribution has also passed the owned-read checks.
            guards.add(() -> readsOwnGrid(parent, child));
            if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("bus.recursiveEmpty", 1);
            return true;
        }

        boolean stillValid() {
            try {
                for (var guard : guards) if (!guard.getAsBoolean()) return false;
                return true;
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }

        private static boolean readsOwnGrid(NetworkStorage parent, MEStorage child) {
            return child != null && child.getClass().getName().equals(STORAGE_BUS)
                    && child.getClass().getClassLoader() == NetworkStorage.class.getClassLoader()
                    && StorageBusRowTransfer.ownsFilter(child.getClass()) && child instanceof ObservedSelfBus bus
                    && bus.aco$stillReadsOwnGrid(parent);
        }
    }

    private record ProjectedMount(StorageBusListing.PreciseRead read, StorageBusReadSet<AEKey> child,
            StorageBusListing.CompositeProjection composite) {}

    private static CompositeStoragePublication<AEKey> emptyPublication() {
        var empty = new CompositeStoragePublication<AEKey>();
        empty.beginUpdate();
        empty.finishUpdate(true);
        return empty;
    }

    public static StorageBusReadSet<AEKey> observe(NetworkStorage network) {
        if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage()) {
            return observeMixed(network, List.of(), true);
        }
        if (!ENABLED) return null;
        boolean exact = MekanismIngressProfile.enabled("infinity");
        var leaves = new ArrayList<MEStorage>();
        if (!collect(network, leaves, new IdentityHashMap<>(), 0, exact) || leaves.size() < 2) return null;
        if (exact && (!allowsCertifiedRead(appeng.api.stacks.KeyCounter.class)
                || !MekanismIngressProfile.verifiedName("appeng.me.service.StorageService")
                || !MekanismIngressProfile.verifiedName("appeng.api.stacks.VariantCounter")
                || !MekanismIngressProfile.verifiedName("appeng.api.stacks.VariantCounter$UnorderedVariantMap")
                || !MekanismIngressProfile.verifiedName("me.ramidzkh.mekae2.ae2.MekanismKey")
                || !MekanismIngressProfile.verifiedName("mekanism.api.chemical.ChemicalStack"))) return null;

        // No callbacks or stateful read wrappers are skipped unless the entire ordered mount list is covered.
        var result = new StorageBusReadSet<AEKey>();
        for (var leaf : leaves) {
            var fields = REGISTRY.get(leaf.getClass()).orElse(null);
            if (fields == null || (exact && !allowsCertifiedRead(leaf.getClass())) || !fields.addObservation(
                    (ExtendedAePlusBigIntegerCellInventoryAccess) leaf, result, exact)) return null;
        }
        return result;
    }

    /** One inspected filtered delegate. Other mounts in its parent network are still visited normally. */
    static List<InfinityStockOwnerMap<?, ?>> filteredOwners(MEStorage delegate) {
        var leaves = new ArrayList<MEStorage>();
        if (!collect(delegate, leaves, new IdentityHashMap<>(), 0, true) || leaves.isEmpty()) return null;
        var result = new ArrayList<InfinityStockOwnerMap<?, ?>>(leaves.size());
        for (var leaf : leaves) {
            if (!InfinityListingOwners.supportedForDelta(leaf.getClass())) return null;
            var fields = REGISTRY.get(leaf.getClass()).orElse(null);
            var owner = fields == null ? null : fields.existingOwner((ExtendedAePlusBigIntegerCellInventoryAccess) leaf);
            if (owner == null) return null;
            result.add(owner);
        }
        return result;
    }

    private static boolean collect(MEStorage storage, List<MEStorage> leaves,
            IdentityHashMap<NetworkStorage, Boolean> path, int depth, boolean filtered) {
        if (storage == null || depth == MAX_DELEGATE_DEPTH) return false;
        var type = storage.getClass();
        if (type.getName().equals(CRAFTING_SINK) && type.getClassLoader() == NetworkStorage.class.getClassLoader()) {
            return !filtered || (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage()
                    ? EMPTY_NATIVE_SINK.get(type) : FILTERED_READ_OWNERS.get(type));
        }
        if (leaves instanceof OrderedMounts ordered && ordered.includeFlux(storage)) return true;
        if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage()
                && (isSmall(storage) || leaves instanceof OrderedMounts && type == BasicCellInventory.class
                        && storage instanceof BasicCellPublicationAccess
                        || type == appeng.me.storage.CompositeStorage.class
                        && storage instanceof CompositeStoragePublicationAccess)) {
            leaves.add(storage);
            return true;
        }
        if (type.getName().equals(CELL) && storage instanceof ExtendedAePlusBigIntegerCellInventoryAccess) {
            leaves.add(storage);
            return true;
        }
        if (type == NetworkStorage.class && storage instanceof NetworkStorageMountsAccess access) {
            var network = (NetworkStorage) storage;
            if (filtered && !FILTERED_READ_OWNERS.get(type)) return InfinityRefreshTrace.decline("mixed.networkOwner", storage);
            if (access.aco$areMountsInUse() || path.put(network, Boolean.TRUE) != null) {
                return InfinityRefreshTrace.decline("mixed.networkReentry", storage);
            }
            try {
                var priorities = access.aco$getPriorityInventory();
                var ordered = leaves instanceof OrderedMounts result ? result : null;
                if (ordered != null && !ordered.observeLayout(access, priorities)) {
                    return InfinityRefreshTrace.decline("mixed.networkLayout", storage);
                }
                for (var group : priorities.values()) {
                    for (var mounted : group) {
                        if (ordered != null && (ordered.includeEmptySelfBus(network, mounted)
                                || path.size() > 1 && path.keySet().stream()
                                .anyMatch(ancestor -> ancestor != network && ordered.includeEmptySelfBus(ancestor, mounted)))) continue;
                        if (!collect(mounted, leaves, path, depth + 1, filtered)) return false;
                    }
                }
                return true;
            } finally {
                path.remove(network);
            }
        }
        if (type.getName().equals(TRACKING) && storage instanceof TrackingStockDelegateAccess tracking) {
            if (filtered && !FILTERED_READ_OWNERS.get(type)) return false;
            var delegate = tracking.aco$getReadDelegate();
            if (leaves instanceof OrderedMounts ordered) {
                ordered.guards.add(() -> tracking.aco$getReadDelegate() == delegate);
            }
            return collect(delegate, leaves, path, depth + 1, filtered);
        }
        if ((type == DriveWatcher.class || type.getName().equals(STORAGE_BUS)
                && type.getClassLoader() == NetworkStorage.class.getClassLoader())
                && storage instanceof StorageBusPublicationAccess wrapper) {
            if (filtered && (!FILTERED_READ_OWNERS.get(type) || !WrapperReads.PINNED)) return false;
            var delegate = wrapper.aco$unfilteredPublicationDelegate();
            if (leaves instanceof OrderedMounts ordered) {
                if (delegate == null && type.getName().equals(STORAGE_BUS)) {
                    return ordered.includeFilteredBus(storage, path, depth);
                }
                ordered.guards.add(() -> wrapper.aco$unfilteredPublicationDelegate() == delegate);
            }
            return collect(delegate, leaves, path, depth + 1, filtered);
        }
        // A mount that inherits the verified empty MEStorage listing contributes
        // no rows or callbacks. It cannot invalidate the other mounts' read set.
        if (leaves instanceof OrderedMounts && EMPTY_NATIVE_SINK.get(type)) return true;
        return InfinityRefreshTrace.decline("mixed.unknownLeaf", storage);
    }

    private static final ClassValue<Boolean> EMPTY_NATIVE_SINK = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            return InheritedListing.usesExactDefault(type, MEStorage.class, "getAvailableStacks", appeng.api.stacks.KeyCounter.class)
                    && StorageWatcherSparseProof.matches(MEStorage.class.getClassLoader(), java.util.Map.of(
                            MEStorage.class.getName(), "b9ae84633bb714f9a224ed073555b0826670c13e2ed58bf8ea6dec91838d9fd5"))
                    && OrderedStockOwners.knownMethodOwners(MEStorage.class, java.util.Set.of(), null,
                            "org.spongepowered.asm.mixin.transformer.meta.MixinMerged");
        }
    };

    private static final ClassValue<Boolean> FILTERED_READ_OWNERS = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            Set<String> allowed = switch (type.getName()) {
                case "appeng.me.storage.NetworkStorage" ->
                    Set.of("NetworkStorageMountsAccessor", "NetworkStorageCraftingPlanGenerationMixin");
                case TRACKING -> Set.of("CrazyAe2TrackingStockDelegateAccessor");
                default -> Set.of();
            };
            return knownReadOwners(type, allowed);
        }
    };

    private static boolean knownReadOwners(Class<?> type, Set<String> allowed) {
        if (MekanismIngressProfile.enabled("infinity")) return allowsCertifiedRead(type);
        try {
            return Mixins.getMixinsForClass(type.getName()).stream().allMatch(mixin -> {
                var name = mixin.getClassName();
                return mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                        && allowed.contains(name.substring(name.lastIndexOf('.') + 1));
            });
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean allowsCertifiedRead(Class<?> type) {
        return MekanismIngressProfile.enabled("infinity") && MekanismIngressProfile.verified(type);
    }

    private static final class WrapperReads {
        private static final boolean PINNED =
                knownReadOwners(appeng.me.storage.MEInventoryHandler.class,
                        Set.of("FilteredStorageGroupMergeMixin", "StorageBusPublicationMixin", "InfinityBusDeltaMixin"))
                && knownReadOwners(appeng.me.storage.DelegatingMEInventory.class, Set.of("DelegatingMEInventoryAccessor"));
    }

    static boolean hasOwnedWrapperReads(Class<?> wrapper) {
        return WrapperReads.PINNED && FILTERED_READ_OWNERS.get(wrapper)
                && knownReadOwners(appeng.api.stacks.KeyCounter.class, Set.of("KeyCounterExecutionIndexMixin",
                        "KeyCounterCalculationIndexMixin", "ProcessingInputLookupMixin", "NativeKeyCounterStockMixin",
                        "KeyCounterEntryIterationMixin", "KeyCounterBigIntegerSidecarLifecycleMixin"));
    }

    private record RegistryFields(Field instance, Field cells, Class<?> dataType, Field amounts) {
        private InfinityStockOwnerMap<?, ?> existingOwner(ExtendedAePlusBigIntegerCellInventoryAccess cell) {
            try {
                var manager = instance.get(null);
                if (manager == null || manager.getClass() != instance.getType()) return null;
                var registry = cells.get(manager);
                if (registry == null || registry.getClass() != HashMap.class) return null;
                var uuid = cell.aco$getExactStorageUuid();
                var data = uuid == null ? null : ((HashMap<?, ?>) registry).get(uuid);
                if (data == null || data.getClass() != dataType) return null;
                return amounts.get(data) instanceof InfinityStockOwnerMap<?, ?> owner ? owner : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        private boolean addObservation(ExtendedAePlusBigIntegerCellInventoryAccess cell, StorageBusReadSet<AEKey> result,
                boolean exact) {
            try {
                var manager = instance.get(null);
                if (manager == null || manager.getClass() != instance.getType()) return false;
                var registry = cells.get(manager);
                if (registry == null || registry.getClass() != HashMap.class) return false;
                var uuid = cell.aco$getExactStorageUuid();
                var data = uuid == null ? null : ((HashMap<?, ?>) registry).get(uuid);
                if (data == null) return exact ? result.addExact(EMPTY, key -> BigInteger.ZERO) : result.add(EMPTY);
                if (data.getClass() != dataType) return false;
                // Registry lookup is read-only. The normal getOrCreate path still runs on fallback.
                if (!(amounts.get(data) instanceof InfinityStockOwnerMap<?, ?> owner)) return false;
                return addOwnerObservation(cell, owner, result, exact);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }

        private boolean addOwnerObservation(ExtendedAePlusBigIntegerCellInventoryAccess cell,
                InfinityStockOwnerMap<?, ?> owner, StorageBusReadSet<AEKey> result, boolean exact) {
            var observed = owner.observe();
            if (observed == null) return false;
            if (result.requiresPublishedTarget()) {
                result.guard(() -> existingOwner(cell) == owner && owner.observe() == observed);
            }
            var source = observed.longDelta().source();
            return exact ? result.addExact(source, key ->
                    owner.get(key) instanceof BigInteger quantity ? quantity : BigInteger.ZERO)
                    : result.add(source);
        }
    }
}
