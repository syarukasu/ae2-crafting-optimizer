package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.RecipeAnswers;
import java.util.Set;
import java.util.function.Function;
import mekanism.common.recipe.lookup.cache.AbstractInputRecipeCache;
import mekanism.common.recipe.lookup.cache.type.IInputCache;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Whether any recipe takes an input, alone or beside another, is answered once for its kind ({@link RecipeAnswers}). */
@Mixin(value = AbstractInputRecipeCache.class, remap = false)
public abstract class MekAnswersMixin implements RecipeAnswers.Keeper {
    @Unique
    private final RecipeAnswers aco$answers = new RecipeAnswers();

    @Override
    public RecipeAnswers aco$answers() {
        return aco$answers;
    }

    @Inject(method = "clear", at = @At("HEAD"), require = 1)
    void aco$forget(CallbackInfo ci) {
        aco$answers.clear();
    }

    @Inject(method = "containsInput", at = @At("HEAD"), cancellable = true, require = 1)
    void aco$knownInput(Level level, Object input, Function<?, ?> extractor, IInputCache<?, ?, ?> table, Set<?> complex,
            CallbackInfoReturnable<Boolean> cir) {
        byte known = aco$answers.known(table, input, RecipeAnswers.ABSENT, RecipeAnswers.ABSENT);
        if (known != RecipeAnswers.UNKNOWN) {
            cir.setReturnValue(known == RecipeAnswers.YES);
        }
    }

    @Inject(method = "containsInput", at = @At("RETURN"), require = 1)
    void aco$learnInput(Level level, Object input, Function<?, ?> extractor, IInputCache<?, ?, ?> table, Set<?> complex,
            CallbackInfoReturnable<Boolean> cir) {
        aco$answers.learn(table, input, RecipeAnswers.ABSENT, RecipeAnswers.ABSENT, cir.getReturnValueZ());
    }

    @Inject(method = "containsPairing", at = @At("HEAD"), cancellable = true, require = 1)
    void aco$knownPair(Level level, Object input, Function<?, ?> extractor, IInputCache<?, ?, ?> table, Set<?> complex,
            Object beside, Function<?, ?> besideExtractor, IInputCache<?, ?, ?> besideTable, Set<?> besideComplex,
            CallbackInfoReturnable<Boolean> cir) {
        byte known = aco$answers.known(table, input, beside, RecipeAnswers.ABSENT);
        if (known != RecipeAnswers.UNKNOWN) {
            cir.setReturnValue(known == RecipeAnswers.YES);
        }
    }

    @Inject(method = "containsPairing", at = @At("RETURN"), require = 1)
    void aco$learnPair(Level level, Object input, Function<?, ?> extractor, IInputCache<?, ?, ?> table, Set<?> complex,
            Object beside, Function<?, ?> besideExtractor, IInputCache<?, ?, ?> besideTable, Set<?> besideComplex,
            CallbackInfoReturnable<Boolean> cir) {
        aco$answers.learn(table, input, beside, RecipeAnswers.ABSENT, cir.getReturnValueZ());
    }
}
