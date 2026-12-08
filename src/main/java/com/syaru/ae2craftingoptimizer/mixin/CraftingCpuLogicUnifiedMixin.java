package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.unified.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.UnifiedJobs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancelling an AE2 CPU (terminal, {@code breakCluster}) cancels its v3 job; what the network cannot
 * take back moves into the CPU's own inventory, which AE2 stores later or drops with the broken CPU.
 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicUnifiedMixin {
    @Shadow
    @Final
    CraftingCPUCluster cluster;

    @Shadow
    public abstract ListCraftingInventory getInventory();

    @Inject(method = "cancel", at = @At("HEAD"), require = 1)
    private void aco$cancelV3(CallbackInfo ci) {
        UnifiedHost host = (UnifiedHost) (Object) cluster;
        UnifiedJobs.cancel(host);
        UnifiedJobs.spill(host.aco$slot(), getInventory());
    }
}
