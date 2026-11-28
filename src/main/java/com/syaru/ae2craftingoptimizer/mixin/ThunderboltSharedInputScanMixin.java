package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.ThunderboltSharedInputScan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.moakiee.thunderbolt.core.crafting.batch.SharedBatchInputs", remap = false)
public abstract class ThunderboltSharedInputScanMixin {
    @Inject(method = "isSharedInput(Lappeng/api/crafting/IPatternDetails;ILappeng/api/stacks/AEKey;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void aco$skipConstantProcessingReturn(IPatternDetails pattern, int slot, AEKey key,
            CallbackInfoReturnable<Boolean> cir) {
        if (ACOConfig.enableNativeExecutionQueries() && ThunderboltSharedInputScan.hasNoReturn(pattern, slot, key)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "hasSharedInputs(Lappeng/api/crafting/IPatternDetails;)Z",
            at = @At("HEAD"), cancellable = true, require = 0, allow = 1)
    private static void aco$reuseNativeInputs(IPatternDetails pattern, CallbackInfoReturnable<Boolean> cir) {
        if (ACOConfig.enableNativeExecutionQueries() && ThunderboltSharedInputScan.supports(pattern)) {
            cir.setReturnValue(ThunderboltSharedInputScan.scan(pattern.getInputs()));
        }
    }
}
