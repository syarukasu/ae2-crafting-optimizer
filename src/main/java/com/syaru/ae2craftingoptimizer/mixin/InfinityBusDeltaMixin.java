package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.IncludeExclude;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioritylist.IPartitionList;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityFilteredStock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class InfinityBusDeltaMixin {
    @Shadow private IPartitionList partitionList;
    @Shadow private IncludeExclude partitionListMode;
    @Shadow protected abstract boolean canExtract(AEKey key);
    @Unique private InfinityFilteredStock aco$filteredOwnerListing;
    @Unique private final KeyCounter aco$emptyFilteredListing = new KeyCounter();

    @Redirect(method = "getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/MEStorage;getAvailableStacks()Lappeng/api/stacks/KeyCounter;"),
            require = 1, allow = 1)
    private KeyCounter aco$readOwnedFilterInput(MEStorage delegate, KeyCounter destination) {
        var type = getClass();
        if (!type.getName().equals("appeng.parts.storagebus.StorageBusPart$StorageBusInventory")
                || type.getClassLoader() != MEInventoryHandler.class.getClassLoader()) return delegate.getAvailableStacks();
        if (aco$filteredOwnerListing == null) aco$filteredOwnerListing = new InfinityFilteredStock();
        var listed = aco$filteredOwnerListing.read(delegate);
        if (partitionListMode == IncludeExclude.WHITELIST && partitionList != null
                && partitionList.getClass() == PrecisePriorityList.class
                && aco$filteredOwnerListing.addPreciseWhitelist(type, listed, destination,
                        (PrecisePriorityList) partitionList, this::canExtract)) {
            return aco$emptyFilteredListing;
        }
        return listed;
    }
}
