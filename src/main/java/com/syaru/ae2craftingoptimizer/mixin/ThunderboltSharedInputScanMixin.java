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
        if (!ACOConfig.enableNativeExecutionQueries()) return;
        if (ThunderboltSharedInputScan.hasNoReturn(pattern, slot, key)) {
            cir.setReturnValue(false);
        } else if (pattern != null && pattern.getClass() == appeng.crafting.pattern.AECraftingPattern.class
                && ThunderboltSharedInputScan.supports(pattern)) {
            var inputs = pattern.getInputs();
            if (slot < 0 || slot >= inputs.length) return;
            int comparison = ThunderboltSharedInputScan.compareTool(inputs[slot], key);
            if (comparison >= 0) cir.setReturnValue(comparison != 0);
        }
    }

    @Inject(method = "hasSharedInputs(Lappeng/api/crafting/IPatternDetails;)Z",
            at = @At("HEAD"), cancellable = true, require = 0, allow = 1)
    private static void aco$reuseNativeInputs(IPatternDetails pattern, CallbackInfoReturnable<Boolean> cir) {
        if (!ACOConfig.enableNativeExecutionQueries()) return;
        if (ThunderboltSharedInputScan.supportsProcessingScan(pattern)) {
            cir.setReturnValue(ThunderboltSharedInputScan.scan(pattern.getInputs(), true));
        } else if (ThunderboltSharedInputScan.supports(pattern)) {
            cir.setReturnValue(ThunderboltSharedInputScan.scan(pattern.getInputs()));
        }
    }
}
