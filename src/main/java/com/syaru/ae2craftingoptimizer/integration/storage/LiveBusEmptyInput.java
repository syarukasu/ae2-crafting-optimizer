package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.CompositeStorage;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.access.NetworkStorageMountsAccess;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Set;

/** Proof taken at MEInventoryHandler's actual delegate read, inside the native recursion guard. */
public final class LiveBusEmptyInput {
    private static final String MERGED = "org.spongepowered.asm.mixin.transformer.meta.MixinMerged";
    private static final String TRACKING = "net.oktawia.crazyae2addons.tracking.TrackingMEStorage";
    private static final Set<String> COUNTER_OWNERS = Set.of("aco:KeyCounterExecutionIndexMixin",
            "aco:KeyCounterCalculationIndexMixin", "aco:ProcessingInputLookupMixin", "aco:NativeKeyCounterStockMixin",
            "aco:KeyCounterEntryIterationMixin", "aco:KeyCounterBigIntegerSidecarLifecycleMixin");

    // Physical resource hashes of the API, listed counter, bus, network and composite are verified by the plugin.
    private static final boolean COMMON = unchanged(MEStorage.class)
            && OrderedStockOwners.knownMethodOwners(KeyCounter.class, COUNTER_OWNERS, "aco:NativeKeyCounterStockMixin", MERGED);
    private static final ClassValue<Boolean> NATIVE_LIST = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if (!COMMON || type == null || type.getClassLoader() != MEStorage.class.getClassLoader()) return false;
            try {
                var method = type.getMethod("getAvailableStacks");
                if (method.getDeclaringClass() != MEStorage.class || !method.isDefault()
                        || method.getReturnType() != KeyCounter.class) return false;
                if (type == NetworkStorage.class) {
                    return OrderedStockOwners.knownMethodOwners(type, Set.of("aco:NetworkStorageMountsAccessor",
                            "aco:NetworkStorageCraftingPlanGenerationMixin"), "aco:NetworkStorageMountsAccessor", MERGED);
                }
                if (type == CompositeStorage.class) {
                    Class<?> cache = Class.forName("appeng.me.storage.CompositeStorage$InventoryCache", false, type.getClassLoader());
                    return OrderedStockOwners.nativeRead(type) && OrderedStockOwners.knownMethodOwners(cache,
                            Set.of("aco:CompositeStorageInventoryCacheMixin"), "aco:CompositeStorageInventoryCacheMixin", MERGED);
                }
                return type.getName().equals(TRACKING) && OrderedStockOwners.knownMethodOwners(type,
                        Set.of("aco:CrazyAe2TrackingStockDelegateAccessor"), "aco:CrazyAe2TrackingStockDelegateAccessor", MERGED);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unknown) {
                return false;
            }
        }
    };

    private LiveBusEmptyInput() {}

    private static boolean unchanged(Class<?> type) {
        return OrderedStockOwners.knownMethodOwners(type, Set.of(), null, MERGED);
    }

    public static MEStorage actualDelegate(MEStorage source) {
        if (source == null || !NATIVE_LIST.get(source.getClass())) return null;
        MEStorage actual = source;
        if (source instanceof TrackingStockDelegateAccess wrapper && source.getClass().getName().equals(TRACKING)) {
            // The pinned wrapper's getAvailableStacks(out) is exactly a call on this live delegate.
            actual = wrapper.aco$getReadDelegate();
            if (actual == null || !NATIVE_LIST.get(actual.getClass())) return null;
        }
        return actual;
    }

    public static NetworkStorage activeGrid(MEStorage source) {
        MEStorage actual = actualDelegate(source);
        if (actual != null && actual.getClass() == NetworkStorage.class && actual instanceof NetworkStorageMountsAccess network
                && network.aco$areMountsInUse()) return (NetworkStorage) actual;
        return null;
    }

    public static boolean isEmptyNow(MEStorage source) {
        MEStorage actual = actualDelegate(source);
        if (actual == null) return false;
        if (actual.getClass() == NetworkStorage.class && actual instanceof NetworkStorageMountsAccess network) {
            return network.aco$areMountsInUse();
        }
        return actual.getClass() == CompositeStorage.class && actual instanceof CompositeStoragePublicationAccess composite
                && composite.aco$orderedcompletelyEmpty();
    }

    public static boolean isEmptyView(KeyCounter value) {
        if (value == null || value.getClass() != KeyCounter.class || !((Object) value instanceof FilteredStockMerge.Counter counter)) return false;
        var groups = counter.aco$storageGroups();
        return groups != null && groups.getClass() == Reference2ObjectOpenHashMap.class && groups.isEmpty();
    }
}
