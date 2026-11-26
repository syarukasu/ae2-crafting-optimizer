package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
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
    @Inject(method = "hasSharedInputs(Lappeng/api/crafting/IPatternDetails;)Z",
            at = @At("HEAD"), cancellable = true, require = 0, allow = 1)
    private static void aco$reuseNativeInputs(IPatternDetails pattern, CallbackInfoReturnable<Boolean> cir) {
        if (ACOConfig.enableNativeExecutionQueries() && ThunderboltSharedInputScan.supports(pattern)) {
            cir.setReturnValue(ThunderboltSharedInputScan.scan(pattern.getInputs()));
        }
    }
}
