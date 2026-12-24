package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancelling an AE2 CPU (terminal, {@code breakCluster}) cancels its v3 job; what the network cannot
 * take back goes to ACO's saved return store, never into the CPU's inventory that a broken CPU drops.
 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicUnifiedMixin {
    @Shadow
    @Final
    CraftingCPUCluster cluster;

    @Inject(method = "cancel", at = @At("HEAD"), require = 1)
    private void aco$cancelV3(CallbackInfo ci) {
        UnifiedJobs.cancel((UnifiedHost) (Object) cluster);
    }
}
