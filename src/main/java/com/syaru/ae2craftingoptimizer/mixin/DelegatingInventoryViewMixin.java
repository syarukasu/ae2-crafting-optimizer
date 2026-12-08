package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.storage.MEStorage;
import appeng.me.storage.DelegatingMEInventory;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** M3: lets the ledger see the cell behind a drive slot. */
@Mixin(value = DelegatingMEInventory.class, remap = false)
public abstract class DelegatingInventoryViewMixin implements DelegateView {
    @Shadow
    private MEStorage delegate;

    @Override
    public MEStorage aco$delegate() {
        return delegate;
    }
}
