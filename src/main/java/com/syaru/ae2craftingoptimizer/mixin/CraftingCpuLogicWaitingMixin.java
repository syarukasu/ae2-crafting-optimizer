package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import com.syaru.ae2craftingoptimizer.api.CpuWaitingHost;
import com.syaru.ae2craftingoptimizer.runtime.CpuWaiting;
import com.syaru.ae2craftingoptimizer.runtime.GridWaiting;
import com.syaru.ae2craftingoptimizer.runtime.Jobs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** M2: mirrors the AE2 CPU's {@code waitingFor} keys into the server-wide waiting mask. */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicWaitingMixin implements CpuWaitingHost {
    @Shadow
    private ExecutingCraftingJob job;

    @Unique
    private final CpuWaiting aco$waiting = new CpuWaiting();

    @Override
    public CpuWaiting aco$cpuWaiting() {
        return aco$waiting;
    }

    @Override
    public boolean aco$hasJob() {
        return job != null;
    }

    @Override
    public Object aco$job() {
        return job;
    }

    @Shadow
    public abstract long insert(AEKey what, long amount, Actionable type);

    @Override
    public long aco$insert(AEKey what, long amount, Actionable type) {
        return insert(what, amount, type);
    }

    /** Every waitingFor insert, extract and clear reaches postChange through the list listener. */
    @Inject(method = "postChange", at = @At("TAIL"), require = 1)
    private void aco$rowChanged(AEKey what, CallbackInfo ci) {
        aco$waiting.onChange(what, Jobs.waiting(job));
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"), require = 1)
    private void aco$submitted(CallbackInfoReturnable<?> cir) {
        aco$resync();
    }

    @Inject(method = {"readFromNBT", "finishJob"}, at = @At("RETURN"), require = 2)
    private void aco$replaced(CallbackInfo ci) {
        aco$resync();
    }

    @Unique
    private void aco$resync() {
        aco$waiting.resync(Jobs.waiting(job));
        GridWaiting.bumpEpoch();
    }
}
