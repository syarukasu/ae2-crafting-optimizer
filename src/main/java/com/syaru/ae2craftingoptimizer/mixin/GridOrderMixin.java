package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.Grid;
import com.syaru.ae2craftingoptimizer.runtime.waiting.GridOrder;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Internal AE2 loops share the same dense traversal until the repo commits a membership change. */
@Mixin(targets = "appeng.hooks.ticking.ServerGridRepo", remap = false)
public abstract class GridOrderMixin {
    @Shadow
    @Final
    private ObjectSet<Grid> networks;
    @Shadow
    @Final
    private ObjectSet<Grid> toAdd;
    @Shadow
    @Final
    private ObjectSet<Grid> toRemove;
    @Unique
    private GridOrder<Grid> aco$order;

    @Inject(method = "getNetworks", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$traversal(CallbackInfoReturnable<Iterable<Grid>> result) {
        if (result.getReturnValue() != networks) {
            return;
        }
        if (aco$order == null) {
            aco$order = new GridOrder<>(() -> networks);
        }
        result.setReturnValue(aco$order);
    }

    @Inject(method = "updateNetworks", at = @At("HEAD"), require = 1)
    private void aco$beforeCommit(CallbackInfo ci) {
        if (!toRemove.isEmpty() || !toAdd.isEmpty()) {
            aco$forget();
        }
    }

    @Inject(method = "clear", at = @At("HEAD"), require = 1)
    private void aco$beforeClear(CallbackInfo ci) {
        aco$forget();
    }

    @Unique
    private void aco$forget() {
        if (aco$order != null) {
            aco$order.invalidate();
        }
    }
}
