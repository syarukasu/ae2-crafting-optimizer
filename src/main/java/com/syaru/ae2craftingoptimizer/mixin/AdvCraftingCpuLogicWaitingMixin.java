package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.CpuWaiting;
import com.syaru.ae2craftingoptimizer.runtime.CpuWaitingHost;
import com.syaru.ae2craftingoptimizer.runtime.GridWaiting;
import com.syaru.ae2craftingoptimizer.runtime.Jobs;
import com.syaru.ae2craftingoptimizer.unified.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.Fronts;
import com.syaru.ae2craftingoptimizer.unified.ShownLogic;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** M2: mirrors the Advanced AE CPU's {@code waitingFor} keys into the server-wide waiting mask. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvCraftingCpuLogicWaitingMixin implements CpuWaitingHost {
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
        return job != null && !((ShownLogic) this).aco$shows();
    }

    @Override
    public boolean aco$awaitsAside() {
        return Fronts.aside((FrontLogic) (Object) this);
    }

    @Override
    public Object aco$job() {
        return aco$hasJob() ? job : null;
    }

    @Shadow
    public abstract long insert(AEKey what, long amount, Actionable type);

    @Override
    public long aco$insert(AEKey what, long amount, Actionable type) {
        return insert(what, amount, type);
    }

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
