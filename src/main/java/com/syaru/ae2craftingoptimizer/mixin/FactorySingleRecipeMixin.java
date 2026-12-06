package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.FactoryMaterialOwners;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.OrderedRecipeOwners;
import com.syaru.ae2craftingoptimizer.mekanism.FactoryMaterialProgram;
import java.util.function.Predicate;
import mekanism.api.recipes.MekanismRecipe;
import mekanism.common.recipe.lookup.cache.InputRecipeCache;
import mekanism.common.recipe.lookup.cache.SingleInputRecipeCache;
import mekanism.common.recipe.lookup.cache.type.IInputCache;
import mekanism.common.recipe.lookup.cache.type.ItemInputCache;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(value = SingleInputRecipeCache.class, remap = false)
public abstract class FactorySingleRecipeMixin {
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(method = "findTypeBasedRecipe(Lnet/minecraft/world/level/Level;Ljava/lang/Object;Ljava/util/function/Predicate;)Lmekanism/api/recipes/MekanismRecipe;",
            at = @At(value = "INVOKE", target = "Lmekanism/common/recipe/lookup/cache/type/IInputCache;findFirstRecipe(Ljava/lang/Object;Ljava/util/function/Predicate;)Lmekanism/api/recipes/MekanismRecipe;"),
            require = 1, allow = 1)
    private MekanismRecipe aco$orderedFactoryRecipes(IInputCache cache, Object value, Predicate<MekanismRecipe> accept) {
        if (((Object) this).getClass() == InputRecipeCache.SingleItem.class
                && cache.getClass() == ItemInputCache.class && value instanceof ItemStack stack
                && OrderedExecutionFeatures.crafting() && OrderedRecipeOwners.ready() && FactoryMaterialOwners.ready()
                && cache instanceof FactoryMaterialProgram.Source source && source.aco$factoryProgram().available()) {
            return source.aco$findFactoryStack(stack, accept);
        }
        return cache.findFirstRecipe(value, accept);
    }
}
