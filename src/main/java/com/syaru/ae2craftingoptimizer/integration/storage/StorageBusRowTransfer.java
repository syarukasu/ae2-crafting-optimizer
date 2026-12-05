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
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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
    private final KeyCounter target;
    private final Reference2ObjectMap<Object, ?> groups;

    private StorageBusRowTransfer(KeyCounter target, Reference2ObjectMap<Object, ?> groups) {
        this.target = target;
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
                ? new StorageBusRowTransfer(target, groups) : null;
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
        if (rows.size() == 1) {
            // Same lookup, plan and commit as one iteration of the general loop; a single row
            // cannot collide in the distinct set, and every decline happens before any write.
            var row = rows.get(0);
            var key = row.key();
            var group = groups.get(key.getPrimaryKey());
            var records = plainRecords(group);
            if (records == null) {
                if (group != null || !canCreatePrimary(key)) return false;
                target.add(key, row.amount());
                return true;
            }
            int slot = records.aco$planExistingPrimaryAdd(key);
            if (slot < 0) return false;
            records.aco$commitExistingPrimaryAdd(slot, key, row.amount());
            return true;
        }
        var distinct = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        var plan = new ArrayList<RowWrite>(rows.size());
        for (var row : rows) {
            var key = row.key();
            var primary = key.getPrimaryKey();
            var group = groups.get(primary);
            var records = plainRecords(group);
            int slot = -1;
            if (records == null) {
                if (group != null || !canCreatePrimary(key) || !distinct.add(primary)) return false;
            } else {
                if (!distinct.add(records)) return false;
                slot = records.aco$planExistingPrimaryAdd(key);
                if (slot < 0) return false;
            }
            plan.add(new RowWrite(records, slot, row));
        }
        // Independent records survive a resize of the outer primary table. New fluid and
        // chemical groups use the pinned, callback-free key methods during native add.
        for (var write : plan) {
            var row = write.row();
            if (write.records() == null) target.add(row.key(), row.amount());
            else write.records().aco$commitExistingPrimaryAdd(write.slot(), row.key(), row.amount());
        }
        return true;
    }

    private FilteredStockMerge.Records existingPlainRecords(AEKey key) {
        return plainRecords(groups.get(key.getPrimaryKey()));
    }

    private static FilteredStockMerge.Records plainRecords(Object group) {
        if (!(group instanceof FilteredStockMerge.Group nativeGroup)) return null;
        var records = nativeGroup.aco$plainListingRecords();
        return FilteredStockMerge.isNativeRecord(records) ? records : null;
    }

    private static boolean canCreatePrimary(AEKey key) {
        return ColdPrimary.BASE_VERIFIED && (key instanceof AEFluidKey fluid && !fluid.hasTag()
                && ResidentStockOwners.plainKey(fluid.getClass()) || VerifiedChemicalKey.matchesDirectDebit(key));
    }

    private static final class ColdPrimary {
        private static final boolean BASE_VERIFIED = StorageWatcherSparseProof.matches(AEKey.class.getClassLoader(),
                Map.of(AEKey.class.getName(), "d92a48b5d62fc5edf3fba3593e32bb86b8a653aa5d404375d622518e5de727f6"))
                && ScopedTransformOwners.matchesPhysical(AEKey.class.getName(), Set.of(), Set.of());
    }

    private record RowWrite(FilteredStockMerge.Records records, int slot, StorageBusNetworkTotals.Amount row) {}
}
