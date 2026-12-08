package com.syaru.ae2craftingoptimizer.mixin.waiting;

import com.syaru.ae2craftingoptimizer.access.WaitingKeyHost;
import com.syaru.ae2craftingoptimizer.optimization.waiting.CraftingWaitingIndex;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** Patch 3: lets the index bind the quantum CPUs that {@code getCpus()} lists. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU", remap = false, priority = 10000)
public abstract class AdvancedAeCpuWaitingMixin implements WaitingKeyHost {
    @Shadow
    @Final
    public AdvCraftingCPULogic craftingLogic;

    @Override
    public boolean aco$bindWaiting(CraftingWaitingIndex index, int epoch) {
        return (Object) craftingLogic instanceof WaitingKeyHost host && host.aco$bindWaiting(index, epoch);
    }
}
