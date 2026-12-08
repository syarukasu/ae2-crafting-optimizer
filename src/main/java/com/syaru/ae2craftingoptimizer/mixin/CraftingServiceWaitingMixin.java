package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.hooks.ticking.TickHandler;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.api.GridWaitingHost;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.GridWaiting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M2: {@code insertIntoCpus} returns 0 at HEAD when no CPU of the grid can take the key. Priority
 * 1100 applies after Advanced AE's overwrite of the method, so the gate also covers its CPUs.
 */
@Mixin(value = CraftingService.class, remap = false, priority = 1100)
public abstract class CraftingServiceWaitingMixin implements GridWaitingHost {
    @Unique
    private final GridWaiting aco$waiting = new GridWaiting(this, ((CraftingService) (Object) this)::getCpus);

    @Override
    public GridWaiting aco$gridWaiting() {
        return aco$waiting;
    }

    @Inject(method = "insertIntoCpus", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$gate(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        if (AcoFlags.ENABLE_WAITING_MASK && aco$waiting.bypass(what, TickHandler.instance().getCurrentTick())) {
            cir.setReturnValue(0L);
        }
    }

    @Inject(method = "insertIntoCpus", at = @At("RETURN"), require = 1)
    private void aco$gateResult(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        aco$waiting.afterInsert(cir.getReturnValue());
    }

    @Inject(method = "updateCPUClusters", at = @At("HEAD"), require = 1)
    private void aco$clustersChanged(CallbackInfo ci) {
        aco$waiting.markDirty();
    }
}
