package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.ClusterOwner;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Exposes the Advanced AE sub-CPU's logic to the waiting census and its cluster to v3 jobs. The
 * cluster's remaining-capacity CPU stays free while v3 jobs run: its storage already leaves out their
 * reservations ({@code AdvCraftingCpuClusterUnifiedMixin}).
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
}
