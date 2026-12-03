package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.access.ExtendedAePlusBigIntegerCellInventoryAccess;
import com.syaru.ae2craftingoptimizer.access.NetworkStorageMountsAccess;
import com.syaru.ae2craftingoptimizer.integration.MekanismIngressProfile;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixins;

/** Read proof for networks containing only inspected, positive Infinity storage contributions. */
public final class InfinityStorageReadSet {
    private static final boolean ENABLED = Boolean.getBoolean("aco.measure.infinityStockOwner");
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

    public static boolean enabled() { return ENABLED || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage(); }

    static boolean isSmall(Object value) { return value instanceof SmallStockEndpoint && OrderedStockOwners.knownSmallOwner(value.getClass()); }

    static boolean appendSmall(StorageBusReadSet<AEKey> set, Object v) {
      try {
        if (!com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() || !(v instanceof SmallStockEndpoint e) || !OrderedStockOwners.knownSmallOwner(v.getClass())) return false;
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
        if (!com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() || root == null) return null;
        OrderedMounts leaves = new OrderedMounts(root);
        if (!collect(root, leaves, new java.util.IdentityHashMap<NetworkStorage, Boolean>(), 0, true) || leaves.isEmpty()) return null;
        StorageBusReadSet<AEKey> result = new StorageBusReadSet<>();
        result.requirePublishedTarget();
        if (!leaves.certifyEmptyPrefix(result)) return null;
        for (MEStorage leaf : leaves) {
            if (leaf.getClass() == appeng.me.storage.CompositeStorage.class && (Object) leaf instanceof CompositeStoragePublicationAccess a) {
              // Assumption: a null source means unpinned.
              var source = a.aco$subscribeToStoragePublication();
              if (source == null || !OrderedStockOwners.nativeRead(leaf.getClass()) || !a.aco$orderedcompletelyEmpty()) return null;
              if (!result.addNativeExact(source, key -> BigInteger.ZERO, a::aco$orderedcompletelyEmpty)) return null;
              continue;
            }
            if (isSmall(leaf)) {
                if (!appendSmall(result, leaf)) return null;
                continue;
            }
            var registry = REGISTRY.get(leaf.getClass()).orElse(null);
            if (registry == null
                    || !(leaf instanceof ExtendedAePlusBigIntegerCellInventoryAccess access)
                    || !OrderedStockOwners.nativeRead(leaf.getClass()) || registry.existingOwner(access) == null
                    || !registry.addObservation(access, result, true)) return null;
        }
        return result;
    }

    private static final class OrderedMounts extends ArrayList<MEStorage> {
        private final MEStorage root;
        private EmptyPrefix lastEmptyBus;
        private boolean closedPrefix;

        private record EmptyPrefix(NetworkStorageMountsAccess owner, List<MEStorage> group, int index, MEStorage bus) {}

        private OrderedMounts(MEStorage root) { this.root = root; }

        private boolean includeEmptyPrefix(NetworkStorage parent, NetworkStorageMountsAccess mountOwner,
                List<MEStorage> group, int index, MEStorage child) {
            if (parent != root || closedPrefix || emptyNativeSink(child)) return false;
            if (!readsOwnGrid(parent, child)) {
                // A real contribution can execute a callback before a subsequent bus is read.
                closedPrefix = true;
                return false;
            }
            lastEmptyBus = new EmptyPrefix(mountOwner, group, index, child);
            return true;
        }

        private boolean certifyEmptyPrefix(StorageBusReadSet<AEKey> result) {
            var last = lastEmptyBus;
            if (last == null) return true;
            var parent = (NetworkStorage) root;
            var proof = FirstObservedEdge.capture(last.owner()::aco$getPriorityInventory, last.bus(), last.group(), last.index(),
                    storage -> emptyNativeSink(storage) || readsOwnGrid(parent, storage),
                    storage -> storage == last.bus() && !last.owner().aco$areMountsInUse() && readsOwnGrid(parent, storage));
            if (proof == null) return false;
            result.guard(proof);
            return true;
        }

        private static boolean readsOwnGrid(NetworkStorage parent, MEStorage child) {
            return child != null && child.getClass().getName().equals(STORAGE_BUS)
                    && child.getClass().getClassLoader() == NetworkStorage.class.getClassLoader()
                    && StorageBusRowTransfer.ownsFilter(child.getClass()) && child instanceof ObservedSelfBus bus
                    && bus.aco$stillReadsOwnGrid(parent);
        }
    }

    private static boolean emptyNativeSink(MEStorage storage) {
        return storage != null && storage.getClass().getName().equals(CRAFTING_SINK)
                && storage.getClass().getClassLoader() == NetworkStorage.class.getClassLoader()
                && EMPTY_NATIVE_SINK.get(storage.getClass());
    }

    private static CompositeStoragePublication<AEKey> emptyPublication() {
        var empty = new CompositeStoragePublication<AEKey>();
        empty.beginUpdate();
        empty.finishUpdate(true);
        return empty;
    }

    public static StorageBusReadSet<AEKey> observe(NetworkStorage network) {
        if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage()) {
            return observeMixed(network);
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
        if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() && (isSmall(storage) || type == appeng.me.storage.CompositeStorage.class && storage instanceof CompositeStoragePublicationAccess access && access.aco$orderedcompletelyEmpty())) {
            leaves.add(storage);
            return true;
        }
        if (type.getName().equals(CELL) && storage instanceof ExtendedAePlusBigIntegerCellInventoryAccess) {
            leaves.add(storage);
            return true;
        }
        if (type == NetworkStorage.class && storage instanceof NetworkStorageMountsAccess access) {
            var network = (NetworkStorage) storage;
            if (filtered && !FILTERED_READ_OWNERS.get(type)) return false;
            if (access.aco$areMountsInUse() || path.put(network, Boolean.TRUE) != null) return false;
            try {
                for (var group : access.aco$getPriorityInventory().values()) {
                    int index = 0;
                    for (var mounted : group) {
                        int currentIndex = index++;
                        if (depth == 0 && leaves instanceof OrderedMounts ordered
                                && ordered.includeEmptyPrefix(network, access, group, currentIndex, mounted)) continue;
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
            return collect(tracking.aco$getReadDelegate(), leaves, path, depth + 1, filtered);
        }
        if ((type == DriveWatcher.class || type.getName().equals(STORAGE_BUS)
                && type.getClassLoader() == NetworkStorage.class.getClassLoader())
                && storage instanceof StorageBusPublicationAccess wrapper) {
            if (filtered && (!FILTERED_READ_OWNERS.get(type) || !WrapperReads.PINNED)) return false;
            return collect(wrapper.aco$unfilteredPublicationDelegate(), leaves, path, depth + 1, filtered);
        }
        return false;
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
                var observed = owner.observe();
                if (observed == null) return false;
                if (result.requiresPublishedTarget()) {
                    result.guard(() -> existingOwner(cell) == owner && owner.observe() == observed);
                }
                var source = observed.longDelta().source();
                return exact ? result.addExact(source, key ->
                        owner.get(key) instanceof BigInteger quantity ? quantity : BigInteger.ZERO)
                        : result.add(source);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
