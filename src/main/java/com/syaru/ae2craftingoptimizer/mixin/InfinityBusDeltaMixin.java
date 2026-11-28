package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityFilteredStock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class InfinityBusDeltaMixin {
    @Unique private InfinityFilteredStock aco$filteredOwnerListing;

    @Redirect(method = "getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/MEStorage;getAvailableStacks()Lappeng/api/stacks/KeyCounter;"),
            require = 0, allow = 1)
    private KeyCounter aco$readOwnedFilterInput(MEStorage delegate) {
        var type = getClass();
        if (!type.getName().equals("appeng.parts.storagebus.StorageBusPart$StorageBusInventory")
                || type.getClassLoader() != MEInventoryHandler.class.getClassLoader()) return delegate.getAvailableStacks();
        if (aco$filteredOwnerListing == null) aco$filteredOwnerListing = new InfinityFilteredStock();
        return aco$filteredOwnerListing.read(delegate);
    }
}
