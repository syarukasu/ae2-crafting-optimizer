package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.runtime.PassContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M4: answers a known-failing input extraction with null at once, observes the others (null means
 * short of stock) and brackets reinjections.
 */
@Mixin(value = CraftingCpuHelper.class, remap = false)
public abstract class CraftingCpuHelperGateMixin {
    @Inject(method = "extractPatternInputs", at = @At("HEAD"), cancellable = true, require = 1)
    private static void aco$knownShort(IPatternDetails details, ICraftingInventory source, Level level,
            KeyCounter outputs, KeyCounter containers, CallbackInfoReturnable<KeyCounter[]> cir) {
        if (PassContext.skipExtraction(source, details)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "extractPatternInputs", at = @At("RETURN"), require = 1)
    private static void aco$extracted(IPatternDetails details, ICraftingInventory source, Level level,
            KeyCounter outputs, KeyCounter containers, CallbackInfoReturnable<KeyCounter[]> cir) {
        PassContext.onExtracted(source, details, cir.getReturnValue() == null);
    }

    @Inject(method = "reinjectPatternInputs", at = @At("HEAD"), require = 1)
    private static void aco$reinjectStart(ICraftingInventory target, KeyCounter[] inputs, CallbackInfo ci) {
        PassContext.reinjecting(target);
    }

    @Inject(method = "reinjectPatternInputs", at = @At("RETURN"), require = 1)
    private static void aco$reinjectEnd(ICraftingInventory target, KeyCounter[] inputs, CallbackInfo ci) {
        PassContext.reinjecting(null);
    }
}
