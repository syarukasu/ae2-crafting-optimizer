package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.api.TargetVerdictHolder;
import com.syaru.ae2craftingoptimizer.runtime.TargetVerdict;
import com.syaru.ae2craftingoptimizer.runtime.PassContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M4: answers a guarded push of the running CPU pass, reports every push's outcome to it and caches
 * the target verdict.
 */
@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderPushMixin implements TargetVerdictHolder {
    @Unique
    private TargetVerdict aco$verdict;

    @Override
    public TargetVerdict aco$verdict() {
        if (aco$verdict == null) {
            aco$verdict = new TargetVerdict();
        }
        return aco$verdict;
    }

    /** A pattern this provider refused in this tick answers false without a call; its other patterns are asked. */
    @Inject(method = "pushPattern", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$guarded(IPatternDetails details, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if (PassContext.refuses(this, details)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "pushPattern", at = @At("RETURN"), require = 1)
    private void aco$pushed(IPatternDetails details, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            PassContext.onPushed(this, details);
        } else {
            PassContext.onRefused(this, details);
        }
    }
}
