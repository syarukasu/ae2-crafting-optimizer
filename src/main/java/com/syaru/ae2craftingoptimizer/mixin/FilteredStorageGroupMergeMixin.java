package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioritylist.DefaultPriorityList;
import appeng.util.prioritylist.IPartitionList;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import com.syaru.ae2craftingoptimizer.integration.storage.LiveFilterFold;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusRowTransfer;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusListing;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Collections;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class FilteredStorageGroupMergeMixin {
    @Shadow private boolean allowExtraction;
    @Shadow private IPartitionList partitionList;
    @Shadow protected abstract boolean canExtract(AEKey key);
    @Unique private FilteredStockMerge aco$filteredGroups;
    @Unique private static final boolean aco$legacyFilteredGroups = Boolean.getBoolean("aco.measure.filteredStockGroups");

    @Unique
    private boolean aco$admitsEveryKey() {
        return allowExtraction && partitionList == DefaultPriorityList.INSTANCE;
    }

    @Redirect(method = "getAvailableStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;iterator()Ljava/util/Iterator;"), require = 1, allow = 1)
    private Iterator<Object2LongMap.Entry<AEKey>> aco$mergeListedGroups(KeyCounter listed, KeyCounter destination) {
        if (OrderedExecutionFeatures.storage() && !aco$legacyFilteredGroups) {
            if (allowExtraction && listed != destination && StorageBusRowTransfer.onServerThread()
                    && StorageBusRowTransfer.ownsFilter(getClass())) {
                if (this instanceof StorageBusListing.PreciseProjection projection
                        && projection.aco$tryPreciseBusListing(listed, destination)) return Collections.emptyIterator();
                if (partitionList != DefaultPriorityList.INSTANCE) return FilteredStockMerge.orderedEntries(listed);
                if (ACOConfig.enableCountedProcessingTransfers() && NativeStockCounterAccess.hasPinnedOpenHashTable()
                        && FilteredStockMerge.nativeOwners()) {
                    if (aco$filteredGroups == null) aco$filteredGroups = new FilteredStockMerge();
                    if (aco$filteredGroups.merge(listed, destination, this::aco$admitsEveryKey, this::canExtract)) {
                        return Collections.emptyIterator();
                    }
                }
                var direct = StorageBusRowTransfer.forTarget(destination);
                if (direct == null) {
                    LiveFilterFold.visitIf(true, () -> FilteredStockMerge.orderedEntries(listed), this::aco$admitsEveryKey,
                            this::canExtract, destination::add);
                } else {
                    LiveFilterFold.visitIf(true, () -> FilteredStockMerge.orderedEntries(listed), this::aco$admitsEveryKey,
                            this::canExtract, destination::add, direct);
                }
                return Collections.emptyIterator();
            }
            return listed.iterator();
        }
        if (aco$legacyFilteredGroups && allowExtraction && partitionList == DefaultPriorityList.INSTANCE
                && getClass().getName().equals("appeng.parts.storagebus.StorageBusPart$StorageBusInventory")
                && ACOConfig.enableExactBigIntegerInventorySnapshots() && ACOConfig.enableCountedProcessingTransfers()
                && NativeStockCounterAccess.hasPinnedOpenHashTable() && FilteredStockMerge.nativeOwners()) {
            if (aco$filteredGroups == null) aco$filteredGroups = new FilteredStockMerge();
            if (aco$filteredGroups.merge(listed, destination,
                    () -> allowExtraction && partitionList == DefaultPriorityList.INSTANCE, this::canExtract)) {
                return Collections.emptyIterator();
            }
        }
        return listed.iterator();
    }
}
