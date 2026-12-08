package com.syaru.ae2craftingoptimizer.mixin.waiting;

import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.access.WaitingKeyHost;
import com.syaru.ae2craftingoptimizer.optimization.waiting.CraftingWaitingIndex;
import com.syaru.ae2craftingoptimizer.optimization.waiting.WaitingIndexAudit;
import com.syaru.ae2craftingoptimizer.optimization.waiting.WaitingKeyTracker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Patch 3: mirrors the standard AE2 CPU's {@code waitingFor} keys into the grid waiting index. */
@Mixin(value = CraftingCpuLogic.class, remap = false, priority = 10000)
public abstract class CraftingCpuLogicWaitingMixin implements WaitingKeyHost {
    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    @Final
    private CraftingCPUCluster cluster;

    @Unique
    private final WaitingKeyTracker aco$waitingKeys = new WaitingKeyTracker(WaitingIndexAudit.STANDARD_CPU);

    @Override
    public boolean aco$bindWaiting(CraftingWaitingIndex index, int epoch) {
        aco$waitingKeys.bind(index, epoch, job);
        return true;
    }

    /** Every waitingFor insert, extract and clear reaches postChange through the list listener. */
    @Inject(method = "postChange", at = @At("TAIL"), require = 1)
    private void aco$waitingKeyChanged(AEKey what, CallbackInfo ci) {
        aco$waitingKeys.onChange(what, job);
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"), require = 1)
    private void aco$waitingJobSubmitted(CallbackInfoReturnable<?> cir) {
        aco$waitingKeys.resync(job, cluster.getGrid());
    }

    @Inject(method = "readFromNBT", at = @At("RETURN"), require = 1)
    private void aco$waitingJobLoaded(CallbackInfo ci) {
        aco$waitingKeys.resync(job, cluster.getGrid());
    }

    /** Finish and cancel both end in finishJob, which clears waitingFor and the job. */
    @Inject(method = "finishJob", at = @At("RETURN"), require = 1)
    private void aco$waitingJobFinished(CallbackInfo ci) {
        aco$waitingKeys.resync(job, cluster.getGrid());
    }
}
