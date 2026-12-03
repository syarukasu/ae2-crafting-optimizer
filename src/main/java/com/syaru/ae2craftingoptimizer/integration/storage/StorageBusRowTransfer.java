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
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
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
        var records = existingPlainRecords(key);
        return records != null && records.aco$addIntoExistingPrimary(key, amount);
    }

    boolean tryTransferPreciseRows(List<StorageBusNetworkTotals.Amount> rows) {
        if (rows.isEmpty()) return true;
        if (!ACOConfig.enableCountedProcessingTransfers()) return false;
        var distinct = Collections.newSetFromMap(new IdentityHashMap<FilteredStockMerge.Records, Boolean>());
        var plan = new ArrayList<RowWrite>(rows.size());
        for (var row : rows) {
            var records = existingPlainRecords(row.key());
            if (records == null || !distinct.add(records)) return false;
            int slot = records.aco$planExistingPrimaryAdd(row.key());
            if (slot < 0) return false;
            plan.add(new RowWrite(records, slot, row));
        }
        // All writes use distinct native tables and invoke no callbacks, so native order is sufficient.
        for (var write : plan) {
            write.records().aco$commitExistingPrimaryAdd(write.slot(), write.row().key(), write.row().amount());
        }
        return true;
    }

    private FilteredStockMerge.Records existingPlainRecords(AEKey key) {
        var group = groups.get(key.getPrimaryKey());
        if (!(group instanceof FilteredStockMerge.Group nativeGroup)) return null;
        var records = nativeGroup.aco$plainListingRecords();
        // This is the existing ordinary signed-long add used by a storage bus, including wraparound.
        // Cold/fuzzy/colliding/foreign groups and all chemical variants take the real KeyCounter.add.
        return records != null && records.getClass().getSuperclass() == Object2LongOpenHashMap.class
                && records.getClass().getClassLoader() == KeyCounter.class.getClassLoader()
                && records.getClass().getName().equals("appeng.api.stacks.AEKey2LongMap$OpenHashMap") ? records : null;
    }

    private record RowWrite(FilteredStockMerge.Records records, int slot, StorageBusNetworkTotals.Amount row) {}
}
