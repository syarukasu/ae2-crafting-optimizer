package com.syaru.ae2craftingoptimizer.mixin;

import appeng.hooks.ticking.TickHandler;
import appeng.me.Grid;
import com.syaru.ae2craftingoptimizer.runtime.waiting.GridOrder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = TickHandler.class, remap = false)
public abstract class PublicGridListMixin {
    @Inject(method = "getGridList", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$publish(CallbackInfoReturnable<Iterable<Grid>> result) {
        Iterable<Grid> view = result.getReturnValue();
        if (view instanceof GridOrder<?>) {
            result.setReturnValue(GridOrder.published(view));
        }
    }
}
