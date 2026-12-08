package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** M3: a handler that filters its listing is never bypassed by the ledger. */
@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class InventoryHandlerFilterMixin implements FilterView {
    @Shadow
    private boolean filterAvailableContents;

    @Override
    public boolean aco$filtersListing() {
        return filterAvailableContents;
    }
}
