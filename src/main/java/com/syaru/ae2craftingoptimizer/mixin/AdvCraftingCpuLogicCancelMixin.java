package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.front.Fronts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancelling an Advanced AE sub-CPU ({@code AdvCraftingCPU.cancelJob}, the cluster's {@code killCpu}) cancels
 * the v3 job its logic fronts ({@link AdvCraftingCpuLogicFrontMixin}) first: held items back, link cancelled,
 * owner told, front cleared. Advanced AE's own {@code cancel} then runs as compiled and, holding no job of its
 * own, leaves the sub-CPU to the cluster's cleanup. A second cancel finds no front and does nothing.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvCraftingCpuLogicCancelMixin {
    @Inject(method = "cancel", at = @At("HEAD"), require = 1)
    private void aco$cancelFront(CallbackInfo ci) {
        Fronts.cancel((FrontLogic) (Object) this);
    }
}
