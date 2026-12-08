package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.IncludeExclude;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioritylist.IPartitionList;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import com.syaru.ae2craftingoptimizer.runtime.PreferredStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M3: a handler that filters its listing is never bypassed by the ledger, and a handler over an
 * infinity cell answers {@code isPreferredStorageFor} in O(1).
 */
@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class InventoryHandlerFilterMixin implements FilterView {
    @Shadow
    private boolean filterAvailableContents;
    @Shadow
    private IPartitionList partitionList;
    @Shadow
    private IncludeExclude partitionListMode;

    @Override
    public boolean aco$filtersListing() {
        return filterAvailableContents;
    }

    /** AE2's answer without the SIMULATE extract when the delegate is an infinity cell ({@link PreferredStorage}). */
    @Inject(method = "isPreferredStorageFor", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$preferredWithoutSimulate(AEKey what, IActionSource source, CallbackInfoReturnable<Boolean> cir) {
        MEStorage delegate = ((DelegateView) this).aco$delegate();
        if (PreferredStorage.applies(delegate)) {
            cir.setReturnValue(aco$listed(what) || PreferredStorage.held(delegate, what, source));
        }
    }

    /** AE2's first test, unchanged: whitelist mode and the key is in the partition list. */
    @Unique
    private boolean aco$listed(AEKey what) {
        return partitionListMode == IncludeExclude.WHITELIST && partitionList.isListed(what);
    }
}
