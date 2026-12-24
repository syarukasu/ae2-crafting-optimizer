package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter;
import com.glodblock.github.extendedae.recipe.CircuitCutterRecipe;
import com.syaru.ae2craftingoptimizer.compat.machines.CutterInputs;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.crafting.Recipe;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter$CutterRecipeContext", remap = false)
public abstract class CutterInputsMixin {
    @Shadow
    @Final
    private TileCircuitCutter host;

    @Inject(method = "testRecipe(Lcom/glodblock/github/extendedae/recipe/CircuitCutterRecipe;)Z",
            at = @At("HEAD"), cancellable = true, require = 0)
    void aco$testCutter(CircuitCutterRecipe recipe, CallbackInfoReturnable<Boolean> cir) {
        if (recipe instanceof Recipe<?> actual && CutterInputs.supported(host, recipe)) {
            cir.setReturnValue(CutterInputs.matches(host, recipe, actual.getResultItem(RegistryAccess.EMPTY)));
        }
    }
}
