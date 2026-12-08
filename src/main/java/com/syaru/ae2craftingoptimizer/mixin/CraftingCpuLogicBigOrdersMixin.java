package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import com.syaru.ae2craftingoptimizer.big.OrderStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * S1-b: a finished window counts, and cancelling the AE2 CPU (idle, or running a window) cancels its
 * big orders.
 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicBigOrdersMixin {
    @Shadow
    @Final
    CraftingCPUCluster cluster;

    @Shadow
    public abstract boolean hasJob();

    @Unique
    private OrderStack aco$orders() {
        return ((BigOrderHolder) (Object) cluster).aco$bigOrders();
    }

    @Inject(method = "finishJob", at = @At("HEAD"), require = 1)
    private void aco$windowFinished(boolean success, CallbackInfo ci) {
        if (success) {
            aco$orders().windowFinished();
        }
    }

    @Inject(method = "cancel", at = @At("HEAD"), require = 1)
    private void aco$cancelOrders(CallbackInfo ci) {
        aco$orders().cpuCancelled(hasJob());
    }
}
