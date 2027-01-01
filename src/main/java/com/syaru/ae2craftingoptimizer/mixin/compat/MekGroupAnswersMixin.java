package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.RecipeAnswers;
import java.util.Set;
import java.util.function.Function;
import mekanism.common.recipe.lookup.cache.TripleInputRecipeCache;
import mekanism.common.recipe.lookup.cache.type.IInputCache;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** {@link MekAnswersMixin} of an input beside two others. */
@Mixin(value = TripleInputRecipeCache.class, remap = false)
public abstract class MekGroupAnswersMixin {
    @Inject(method = "containsGrouping", at = @At("HEAD"), cancellable = true, require = 1)
    void aco$knownGroup(Level level, Object input, Function<?, ?> extractor, IInputCache<?, ?, ?> table, Set<?> complex,
            Object second, Function<?, ?> secondExtractor, IInputCache<?, ?, ?> secondTable, Set<?> secondComplex,
            Object third, Function<?, ?> thirdExtractor, IInputCache<?, ?, ?> thirdTable, Set<?> thirdComplex,
            CallbackInfoReturnable<Boolean> cir) {
        byte known = ((RecipeAnswers.Keeper) this).aco$answers().known(table, input, second, third);
        if (known != RecipeAnswers.UNKNOWN) {
            cir.setReturnValue(known == RecipeAnswers.YES);
        }
    }

    @Inject(method = "containsGrouping", at = @At("RETURN"), require = 1)
    void aco$learnGroup(Level level, Object input, Function<?, ?> extractor, IInputCache<?, ?, ?> table, Set<?> complex,
            Object second, Function<?, ?> secondExtractor, IInputCache<?, ?, ?> secondTable, Set<?> secondComplex,
            Object third, Function<?, ?> thirdExtractor, IInputCache<?, ?, ?> thirdTable, Set<?> thirdComplex,
            CallbackInfoReturnable<Boolean> cir) {
        ((RecipeAnswers.Keeper) this).aco$answers().learn(table, input, second, third, cir.getReturnValueZ());
    }
}
