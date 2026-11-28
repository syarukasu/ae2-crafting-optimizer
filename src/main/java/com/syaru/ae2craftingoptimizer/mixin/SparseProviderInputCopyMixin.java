package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.optimization.SparseProviderInputCopy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = AEProcessingPattern.class, remap = false)
public abstract class SparseProviderInputCopyMixin {
    @Redirect(method = "pushInputsToExternalInventory", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;addAll(Lappeng/api/stacks/KeyCounter;)V"),
            require = 1, allow = 1)
    private void aco$copySparseProviderInput(KeyCounter snapshot, KeyCounter source) {
        SparseProviderInputCopy.append(snapshot, source);
    }
}
