package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes the AE2 CPU's logic to the waiting census. */
@Mixin(value = CraftingCPUCluster.class, remap = false)
public abstract class CraftingCpuClusterLogicMixin implements CpuLogicOwner {
    @Shadow
    @Final
    public CraftingCpuLogic craftingLogic;

    @Override
    public Object aco$craftingLogic() {
        return craftingLogic;
    }
}
