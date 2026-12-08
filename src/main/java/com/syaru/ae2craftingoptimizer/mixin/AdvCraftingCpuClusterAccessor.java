package com.syaru.ae2craftingoptimizer.mixin;

import java.util.UUID;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The cluster an Advanced AE sub-CPU belongs to, and its id there. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU", remap = false)
public interface AdvCraftingCpuClusterAccessor {
    @Accessor("cluster")
    AdvCraftingCPUCluster aco$owningCluster();

    @Accessor("uniqueId")
    UUID aco$uniqueId();
}
