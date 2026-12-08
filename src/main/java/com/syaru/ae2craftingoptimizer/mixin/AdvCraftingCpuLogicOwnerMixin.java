package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.ClusterOwner;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import com.syaru.ae2craftingoptimizer.unified.UnifiedHost;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Exposes the Advanced AE sub-CPU's logic to the waiting census and its cluster to v3 jobs; a sub-CPU
 * (the cluster's remaining-capacity CPU included) is busy while its cluster runs v3 work, so AE2 does
 * not pick it.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU", remap = false)
public abstract class AdvCraftingCpuLogicOwnerMixin implements CpuLogicOwner, ClusterOwner {
    @Shadow
    @Final
    public AdvCraftingCPULogic craftingLogic;

    @Override
    public Object aco$craftingLogic() {
        return craftingLogic;
    }

    @Override
    public Object aco$cluster() {
        return ((AdvCraftingCpuClusterAccessor) this).aco$owningCluster();
    }

    @Inject(method = "isBusy", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$busyWithV3(CallbackInfoReturnable<Boolean> cir) {
        if (aco$cluster() instanceof UnifiedHost host && host.aco$slot().busy()) {
            cir.setReturnValue(true);
        }
    }
}
