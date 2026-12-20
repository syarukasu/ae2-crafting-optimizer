package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.compat.FactoryInputs;
import com.syaru.ae2craftingoptimizer.compat.RecipeFlushes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Whenever Mekanism drops its recipe caches (a data reload on the server, a recipe sync or a disconnect on the client),
 * {@link FactoryInputs} drops its answers too. Applied together with {@code MekInputCacheMixin} or not at all; the
 * marker it adds is what lets {@link FactoryInputs} keep answers.
 */
@Pseudo
@Mixin(targets = "mekanism.common.recipe.MekanismRecipeType", remap = false)
public abstract class MekRecipeFlushMixin implements RecipeFlushes {
    @Inject(method = "clearCache", at = @At("HEAD"), require = 1)
    private static void aco$flush(CallbackInfo ci) {
        FactoryInputs.flush();
    }
}
