package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern.CraftingGridAccessor;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.runtime.CraftingLayout;
import com.syaru.ae2craftingoptimizer.runtime.CraftingSlots;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AECraftingPattern.class, remap = false)
public abstract class CraftingGridFillMixin implements CraftingLayout {
    @Shadow
    @Final
    private int[] sparseToCompressed;

    @Unique
    private volatile CraftingSlots aco$layout;

    @Inject(method = "fillCraftingGrid", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$fill(KeyCounter[] inputs, CraftingGridAccessor grid, CallbackInfo ci) {
        if (aco$layout().fill(inputs, grid)) {
            ci.cancel();
        }
    }

    @Override
    public CraftingSlots aco$layout() {
        CraftingSlots slots = aco$layout;
        if (slots == null) {
            slots = CraftingSlots.of((AECraftingPattern) (Object) this, sparseToCompressed);
            aco$layout = slots;
        }
        return slots;
    }
}
