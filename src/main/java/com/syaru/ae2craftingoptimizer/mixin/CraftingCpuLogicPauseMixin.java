package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.unified.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.PausableLogic;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2-UELM's button that pauses a crafting CPU's job, for a craft that runs as a v3 job: the logic holds no job of its
 * own then, or one that only shows the craft, so it keeps the pause itself, saved with the CPU. A paused craft pushes
 * nothing and still takes what comes back, as AE2-UELM's own. Applied to an AE2 that has the button only.
 */
@Pseudo
@Mixin(targets = "appeng.crafting.execution.CraftingCpuLogic", remap = false)
public abstract class CraftingCpuLogicPauseMixin implements PausableLogic {
    @Unique
    private static final String ACO_PAUSED = "aco:paused";

    @Unique
    private boolean aco$paused;

    @Shadow
    public abstract boolean isJobSuspended();

    @Override
    public boolean aco$paused() {
        return aco$paused;
    }

    /** With no front the logic answers for its own job, as AE2-UELM wrote it. */
    @Override
    public boolean aco$ownPaused() {
        return isJobSuspended();
    }

    @Override
    public void aco$pause(boolean paused) {
        aco$paused = paused;
    }

    @Unique
    private boolean aco$fronts() {
        return ((FrontLogic) this).aco$front() != null;
    }

    @Inject(method = "isJobSuspended", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontPaused(CallbackInfoReturnable<Boolean> cir) {
        if (aco$fronts()) {
            cir.setReturnValue(aco$paused);
        }
    }

    @Inject(method = "setJobSuspended", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$pauseFront(boolean paused, CallbackInfo ci) {
        if (aco$fronts()) {
            aco$paused = paused;
            ((FrontLogic) this).aco$touch();
            ci.cancel();
        }
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"), require = 1)
    private void aco$savePause(CompoundTag data, CallbackInfo ci) {
        if (aco$paused && aco$fronts()) {
            data.putBoolean(ACO_PAUSED, true);
        }
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), require = 1)
    private void aco$loadPause(CompoundTag data, CallbackInfo ci) {
        aco$paused = data.getBoolean(ACO_PAUSED);
    }
}
