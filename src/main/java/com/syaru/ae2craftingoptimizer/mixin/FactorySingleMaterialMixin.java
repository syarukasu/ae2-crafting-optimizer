package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.FactoryMaterialOwners;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.OrderedRecipeOwners;
import com.syaru.ae2craftingoptimizer.mekanism.FactoryMaterialProgram;
import mekanism.common.recipe.lookup.cache.AbstractInputRecipeCache;
import mekanism.common.recipe.lookup.cache.InputRecipeCache;
import mekanism.common.recipe.lookup.cache.type.IInputCache;
import mekanism.common.recipe.lookup.cache.type.ItemInputCache;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(value = AbstractInputRecipeCache.class, remap = false)
public abstract class FactorySingleMaterialMixin {
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(method = "containsInput(Lnet/minecraft/world/level/Level;Ljava/lang/Object;Ljava/util/function/Function;Lmekanism/common/recipe/lookup/cache/type/IInputCache;Ljava/util/Set;)Z",
            at = @At(value = "INVOKE", target = "Lmekanism/common/recipe/lookup/cache/type/IInputCache;contains(Ljava/lang/Object;)Z"),
            require = 1, allow = 1)
    private boolean aco$registeredFactoryInput(IInputCache cache, Object value) {
        if (cache.getClass() == ItemInputCache.class && value instanceof ItemStack stack
                && OrderedExecutionFeatures.crafting() && OrderedRecipeOwners.ready()
                && (((Object) this).getClass() == InputRecipeCache.SingleItem.class && FactoryMaterialOwners.ready()
                        || FactoryMaterialOwners.itemChemicalReady(this))
                && cache instanceof FactoryMaterialProgram.Source source && source.aco$factoryProgram() != null
                && source.aco$factoryProgram().available()) {
            return source.aco$containsFactoryStack(stack);
        }
        return cache.contains(value);
    }
}
