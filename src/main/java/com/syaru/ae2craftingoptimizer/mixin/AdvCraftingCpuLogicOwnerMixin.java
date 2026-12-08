package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes the Advanced AE CPU's logic to the waiting census. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU", remap = false)
public abstract class AdvCraftingCpuLogicOwnerMixin implements CpuLogicOwner {
    @Shadow
    @Final
    public AdvCraftingCPULogic craftingLogic;

    @Override
    public Object aco$craftingLogic() {
        return craftingLogic;
    }
}
