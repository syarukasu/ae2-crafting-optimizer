package com.syaru.ae2craftingoptimizer.mixin.waiting;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.WaitingKeyHost;
import com.syaru.ae2craftingoptimizer.optimization.waiting.CraftingWaitingIndex;
import com.syaru.ae2craftingoptimizer.optimization.waiting.WaitingIndexAudit;
import com.syaru.ae2craftingoptimizer.optimization.waiting.WaitingKeyTracker;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Patch 3: mirrors an Advanced AE quantum CPU's {@code waitingFor} keys into the grid waiting index. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false, priority = 10000)
public abstract class AdvancedAeLogicWaitingMixin implements WaitingKeyHost {
    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    @Final
    AdvCraftingCPU cpu;

    @Unique
    private final WaitingKeyTracker aco$waitingKeys = new WaitingKeyTracker(WaitingIndexAudit.ADVANCED_CPU);

    @Override
    public boolean aco$bindWaiting(CraftingWaitingIndex index, int epoch) {
        aco$waitingKeys.bind(index, epoch, job);
        return true;
    }

    @Inject(method = "postChange", at = @At("TAIL"), require = 1)
    private void aco$waitingKeyChanged(AEKey what, CallbackInfo ci) {
        aco$waitingKeys.onChange(what, job);
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"), require = 1)
    private void aco$waitingJobSubmitted(CallbackInfoReturnable<?> cir) {
        aco$waitingKeys.resync(job, cpu.getGrid());
    }

    @Inject(method = "readFromNBT", at = @At("RETURN"), require = 1)
    private void aco$waitingJobLoaded(CallbackInfo ci) {
        aco$waitingKeys.resync(job, cpu.getGrid());
    }

    @Inject(method = "finishJob", at = @At("RETURN"), require = 1)
    private void aco$waitingJobFinished(CallbackInfo ci) {
        aco$waitingKeys.resync(job, cpu.getGrid());
    }
}
