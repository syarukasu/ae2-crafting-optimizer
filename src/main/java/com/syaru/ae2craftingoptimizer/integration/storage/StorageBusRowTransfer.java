package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioritylist.DefaultPriorityList;
import appeng.util.prioritylist.IPartitionList;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Set;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Consumes a real filtered-bus listing at the original write position. */
public final class StorageBusRowTransfer implements LiveFilterFold.FreshTransfer<AEKey> {
    private static final String BUS = "appeng.parts.storagebus.StorageBusPart$StorageBusInventory";
    private static final String MERGED = "org.spongepowered.asm.mixin.transformer.meta.MixinMerged";
    private static final Set<String> HANDLER_OWNERS = Set.of(
            "aco:StorageBusPublicationMixin", "aco:FilteredStorageGroupMergeMixin", "aco:InfinityBusDeltaMixin");

    // The loading plugin pins the handler, exact native bus, default filter, and filter interface before applying the redirect.
    private static final ClassValue<Boolean> FILTER = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            return type.getName().equals(BUS) && type.getSuperclass() == MEInventoryHandler.class
                    && type.getClassLoader() == MEInventoryHandler.class.getClassLoader()
                    && OrderedStockOwners.knownMethodOwners(type, Set.of(), null, MERGED)
                    && OrderedStockOwners.knownMethodOwners(MEInventoryHandler.class, HANDLER_OWNERS,
                            "aco:FilteredStorageGroupMergeMixin", MERGED)
                    && OrderedStockOwners.knownMethodOwners(IPartitionList.class, Set.of(), null, MERGED)
                    && OrderedStockOwners.knownMethodOwners(DefaultPriorityList.class, Set.of(), null, MERGED);
        }
    };

    // Supplied by the live destination. Never retain a records object or a group across a callback.
    private final Reference2ObjectMap<Object, ?> groups;

    private StorageBusRowTransfer(Reference2ObjectMap<Object, ?> groups) {
        this.groups = groups;
    }

    public static boolean ownsFilter(Class<?> type) {
        return FILTER.get(type);
    }

    public static boolean onServerThread() {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    public static StorageBusRowTransfer forTarget(KeyCounter target) {
        if (target.getClass() != KeyCounter.class || !((Object) target instanceof FilteredStockMerge.ExecutionIndex)
                || !((Object) target instanceof FilteredStockMerge.Counter counter)
                || !NativeStockCounterAccess.hasPinnedOpenHashTable() || !FilteredStockMerge.nativeOwners()) {
            return null;
        }
        var groups = counter.aco$storageGroups();
        return groups != null && groups.getClass() == Reference2ObjectOpenHashMap.class
                ? new StorageBusRowTransfer(groups) : null;
    }

    @Override public boolean tryTransferFresh(AEKey key, long amount) {
        if (key == null || !ACOConfig.enableCountedProcessingTransfers()
                || key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class) {
            return false;
        }
        var group = groups.get(key.getPrimaryKey());
        if (!(group instanceof FilteredStockMerge.Group nativeGroup)) return false;
        var records = nativeGroup.aco$plainListingRecords();
        // This is the existing ordinary signed-long add used by a storage bus, including wraparound.
        // Cold/fuzzy/colliding/foreign groups and all chemical variants take the real KeyCounter.add.
        return records != null && records.getClass().getSuperclass() == Object2LongOpenHashMap.class
                && records.aco$addIntoExistingPrimary(key, amount);
    }
}
