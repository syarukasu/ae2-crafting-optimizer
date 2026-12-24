package com.syaru.ae2craftingoptimizer.mixin;

import appeng.blockentity.misc.InscriberBlockEntity;
import appeng.recipes.handlers.InscriberRecipe;
import appeng.util.inv.AppEngInternalInventory;
import com.syaru.ae2craftingoptimizer.runtime.target.InventoryProbe;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The uncached recipe lookup, animation, powered work and extraction stay with the inscriber. */
@Mixin(value = InscriberBlockEntity.class, remap = false)
public abstract class InscriberWorkMixin {
    @Shadow
    private InscriberRecipe cachedTask;
    @Shadow
    @Final
    private AppEngInternalInventory sideItemHandler;

    @Inject(method = "hasCraftWork", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$checkSpace(CallbackInfoReturnable<Boolean> cir) {
        if (InventoryProbe.canSimulate(cachedTask, sideItemHandler)) {
            cir.setReturnValue(InventoryProbe.simulatedFit(cachedTask.getResultItem(), sideItemHandler));
        }
    }
}
