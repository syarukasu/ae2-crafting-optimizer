package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.access.ExtendedAePlusBigIntegerCellInventoryAccess;
import com.syaru.ae2craftingoptimizer.access.NetworkStorageMountsAccess;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;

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

    public static boolean enabled() { return ENABLED; }

    private static CompositeStoragePublication<AEKey> emptyPublication() {
        var empty = new CompositeStoragePublication<AEKey>();
        empty.beginUpdate();
        empty.finishUpdate(true);
        return empty;
    }

    public static StorageBusReadSet<AEKey> observe(NetworkStorage network) {
        if (!ENABLED) return null;
        var leaves = new ArrayList<MEStorage>();
        if (!collect(network, leaves, new IdentityHashMap<>(), 0) || leaves.size() < 2) return null;

        // No callbacks or stateful read wrappers are skipped unless the entire ordered mount list is covered.
        var result = new StorageBusReadSet<AEKey>();
        for (var leaf : leaves) {
            var fields = REGISTRY.get(leaf.getClass()).orElse(null);
            var source = fields == null ? null : fields.observe((ExtendedAePlusBigIntegerCellInventoryAccess) leaf);
            if (source == null || !result.add(source)) return null;
        }
        return result;
    }

    private static boolean collect(MEStorage storage, List<MEStorage> leaves,
            IdentityHashMap<NetworkStorage, Boolean> path, int depth) {
        if (storage == null || depth == MAX_DELEGATE_DEPTH) return false;
        var type = storage.getClass();
        if (type.getName().equals(CRAFTING_SINK) && type.getClassLoader() == NetworkStorage.class.getClassLoader()) {
            return true;
        }
        if (type.getName().equals(CELL) && storage instanceof ExtendedAePlusBigIntegerCellInventoryAccess) {
            leaves.add(storage);
            return true;
        }
        if (type == NetworkStorage.class && storage instanceof NetworkStorageMountsAccess access) {
            var network = (NetworkStorage) storage;
            if (access.aco$areMountsInUse() || path.put(network, Boolean.TRUE) != null) return false;
            try {
                for (var group : access.aco$getPriorityInventory().values()) {
                    for (var mounted : group) {
                        if (!collect(mounted, leaves, path, depth + 1)) return false;
                    }
                }
                return true;
            } finally {
                path.remove(network);
            }
        }
        if (type.getName().equals(TRACKING) && storage instanceof TrackingStockDelegateAccess tracking) {
            return collect(tracking.aco$getReadDelegate(), leaves, path, depth + 1);
        }
        if ((type == DriveWatcher.class || type.getName().equals(STORAGE_BUS)
                && type.getClassLoader() == NetworkStorage.class.getClassLoader())
                && storage instanceof StorageBusPublicationAccess wrapper) {
            return collect(wrapper.aco$unfilteredPublicationDelegate(), leaves, path, depth + 1);
        }
        return false;
    }

    private record RegistryFields(Field instance, Field cells, Class<?> dataType, Field amounts) {
        private CompositeStoragePublication<AEKey> observe(ExtendedAePlusBigIntegerCellInventoryAccess cell) {
            try {
                var manager = instance.get(null);
                if (manager == null || manager.getClass() != instance.getType()) return null;
                var registry = cells.get(manager);
                if (registry == null || registry.getClass() != HashMap.class) return null;
                var uuid = cell.aco$getExactStorageUuid();
                var data = uuid == null ? null : ((HashMap<?, ?>) registry).get(uuid);
                if (data == null) return EMPTY;
                if (data.getClass() != dataType) return null;
                // Registry lookup is read-only. The normal getOrCreate path still runs on fallback.
                if (!(amounts.get(data) instanceof InfinityStockOwnerMap<?, ?> owner)) return null;
                var observed = owner.observe();
                return observed == null ? null : observed.longDelta().source();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
