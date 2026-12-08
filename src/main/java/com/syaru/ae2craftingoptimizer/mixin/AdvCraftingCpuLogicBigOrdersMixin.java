package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.WindowJobs;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * S1-b on Advanced AE: a sub-CPU's finished or cancelled job ({@code finishJob}, which {@code cancel}
 * also ends in) is reported to its cluster, which counts its big order's window or cancels the orders.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvCraftingCpuLogicBigOrdersMixin {
    @Shadow
    @Final
    AdvCraftingCPU cpu;

    @Inject(method = "finishJob", at = @At("HEAD"), require = 1)
    private void aco$jobFinished(boolean success, CallbackInfo ci) {
        aco$report(success);
    }

    @Unique
    private void aco$report(boolean success) {
        AdvCraftingCpuClusterAccessor access = (AdvCraftingCpuClusterAccessor) cpu;
        if (access.aco$owningCluster() instanceof WindowJobs jobs) {
            jobs.aco$jobEnded(access.aco$uniqueId(), success);
        }
    }
}
