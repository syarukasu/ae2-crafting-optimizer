package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.unified.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.Fronts;
import com.syaru.ae2craftingoptimizer.unified.OwnJobs;
import com.syaru.ae2craftingoptimizer.unified.ShownLogic;
import net.minecraft.nbt.CompoundTag;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Where another mod looks at an Advanced AE sub-CPU's logic, the logic keeps Advanced AE's own job while the v3 engine
 * runs the craft ({@link ShownLogic}), as {@link CraftingCpuLogicShownMixin} does for an AE2 CPU.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvCraftingCpuLogicShownMixin implements ShownLogic {
    @Shadow
    private ExecutingCraftingJob job;

    @Unique
    private boolean aco$shown;

    @Shadow
    private void finishJob(boolean success) {
        throw new AssertionError();
    }

    @Override
    public boolean aco$shows() {
        return aco$shown;
    }

    @Override
    public void aco$shows(boolean shown) {
        aco$shown = shown;
    }

    @Override
    public JobAccess aco$held() {
        return (JobAccess) (Object) job;
    }

    @Override
    public void aco$finishHeld(boolean success) {
        finishJob(success);
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"), require = 1)
    private void aco$takeOver(IGrid grid, ICraftingPlan plan, IActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        OwnJobs.submitted((FrontLogic) (Object) this, plan, cir.getReturnValue());
    }

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$pushNothing(CallbackInfoReturnable<Integer> cir) {
        if (aco$shown) {
            cir.setReturnValue(0);
        }
    }

    @Inject(method = "insert", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$awaitNothing(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        if (aco$shown) {
            cir.setReturnValue(0L);
        }
    }

    @Inject(method = "finishJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$finishV3(boolean success, CallbackInfo ci) {
        if (aco$shown && Fronts.finish((FrontLogic) (Object) this, success)) {
            ci.cancel();
        }
    }

    @Inject(method = "readFromNBT", at = @At("HEAD"), require = 1)
    private void aco$unpackShown(CompoundTag data, CallbackInfo ci) {
        Fronts.beforeLoad((FrontLogic) (Object) this, data);
    }
}
