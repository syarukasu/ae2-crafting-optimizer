package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.ledger.CompositeSnapshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe the real buffer swap, including rebuilds initiated outside the ledger. */
@Mixin(targets = "appeng.me.storage.CompositeStorage$InventoryCache", remap = false)
public abstract class CompositeCacheMixin {
    @Unique
    private CompositeSnapshot.View aco$owner;
    @Shadow
    private KeyCounter frontBuffer;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void aco$bind(CompositeStorage parent, CallbackInfo ci) {
        if (parent instanceof CompositeSnapshot.View view && !ForeignMixins.ledgerVetoed(getClass())) {
            aco$owner = view;
        }
    }

    @Inject(method = "update", at = @At("HEAD"), require = 1)
    private void aco$begin(CallbackInfoReturnable<Boolean> ci) {
        if (aco$owner != null) {
            aco$owner.aco$cache().begin();
        }
    }

    @Inject(method = "update", at = @At("RETURN"), require = 1)
    private void aco$complete(CallbackInfoReturnable<Boolean> ci) {
        if (aco$owner != null) {
            aco$owner.aco$cache().complete(frontBuffer, ci.getReturnValueZ());
        }
    }
}
