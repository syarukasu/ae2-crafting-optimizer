package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.FactoryMaterialOwners;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.OrderedRecipeOwners;
import com.syaru.ae2craftingoptimizer.mekanism.FactoryMaterialProgram;
import java.util.function.Predicate;
import mekanism.api.recipes.MekanismRecipe;
import mekanism.common.recipe.lookup.cache.DoubleInputRecipeCache;
import mekanism.common.recipe.lookup.cache.type.IInputCache;
import mekanism.common.recipe.lookup.cache.type.ItemInputCache;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(value = DoubleInputRecipeCache.class, remap = false)
public abstract class FactoryItemChemicalRecipeMixin {
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(method = {
            "findTypeBasedRecipe(Lnet/minecraft/world/level/Level;Ljava/lang/Object;Ljava/lang/Object;Ljava/util/function/Predicate;)Lmekanism/api/recipes/MekanismRecipe;",
            "findFirstRecipe(Lnet/minecraft/world/level/Level;Ljava/lang/Object;Ljava/lang/Object;Z)Lmekanism/api/recipes/MekanismRecipe;"},
            at = @At(value = "INVOKE", ordinal = 0, target =
                    "Lmekanism/common/recipe/lookup/cache/type/IInputCache;findFirstRecipe(Ljava/lang/Object;Ljava/util/function/Predicate;)Lmekanism/api/recipes/MekanismRecipe;"),
            require = 2, allow = 2)
    private MekanismRecipe aco$findRegisteredItemRecipe(IInputCache cache, Object value, Predicate<MekanismRecipe> accept) {
        // The native caller already combined this attempt's chemical input with its output check.
        if (cache.getClass() == ItemInputCache.class && value instanceof ItemStack stack
                && OrderedExecutionFeatures.crafting() && OrderedRecipeOwners.ready()
                && FactoryMaterialOwners.itemChemicalReady(this)
                && cache instanceof FactoryMaterialProgram.Source source && source.aco$factoryProgram() != null
                && source.aco$factoryProgram().available()) {
            return source.aco$findFactoryStack(stack, accept);
        }
        return cache.findFirstRecipe(value, accept);
    }
}
