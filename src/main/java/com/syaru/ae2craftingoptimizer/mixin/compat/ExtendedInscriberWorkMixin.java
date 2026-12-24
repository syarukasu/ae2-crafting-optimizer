package com.syaru.ae2craftingoptimizer.mixin.compat;

import appeng.recipes.handlers.InscriberRecipe;
import appeng.util.inv.AppEngInternalInventory;
import com.syaru.ae2craftingoptimizer.runtime.target.InventoryProbe;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.me.InscriberThread", remap = false)
public abstract class ExtendedInscriberWorkMixin {
    @Shadow
    private InscriberRecipe cachedTask;
    @Shadow
    @Final
    private AppEngInternalInventory sideItemHandler;

    @Inject(method = "hasCraftWork", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$checkThreadSpace(CallbackInfoReturnable<Boolean> cir) {
        if (InventoryProbe.canSimulate(cachedTask, sideItemHandler)) {
            cir.setReturnValue(InventoryProbe.simulatedFit(cachedTask.getResultItem(), sideItemHandler));
        }
    }
}
