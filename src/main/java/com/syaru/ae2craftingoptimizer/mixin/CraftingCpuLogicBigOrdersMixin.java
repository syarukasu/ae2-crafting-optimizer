package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import com.syaru.ae2craftingoptimizer.big.OrderStack;
import com.syaru.ae2craftingoptimizer.big.WindowHost;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * S1-b: the AE2 CPU's ticks drive its big orders; a finished window counts, and cancelling the CPU
 * (idle, or running a window) cancels its big orders.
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

    @Inject(method = "tickCraftingLogic", at = @At("HEAD"), require = 1)
    private void aco$tickOrders(IEnergyService energy, CraftingService crafting, CallbackInfo ci) {
        OrderStack orders = aco$orders();
        if (!orders.isEmpty() && cluster.getLevel() != null) {
            orders.tick((WindowHost) (Object) cluster, cluster.getLevel().getGameTime());
        }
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
