package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismRecipeBucketSearch;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import mekanism.api.recipes.MekanismRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets = "mekanism.common.recipe.lookup.cache.type.BaseInputCache", remap = false)
public abstract class MekanismRecipeBucketSearchMixin {
    @Inject(method = "findFirstRecipe(Ljava/util/Collection;Ljava/util/function/Predicate;)Lmekanism/api/recipes/MekanismRecipe;",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$findFirstInNativeBucket(Collection<MekanismRecipe> candidates, Predicate<MekanismRecipe> test,
            CallbackInfoReturnable<MekanismRecipe> cir) {
        if (ACOConfig.enableKeyCounterEntryIteration() && test != null
                && candidates != null && candidates.getClass() == HashSet.class) {
            cir.setReturnValue(new MekanismRecipeBucketSearch<>(test).firstIn((HashSet<MekanismRecipe>) candidates));
        }
    }

    @Inject(method = "contains(Ljava/lang/Object;Ljava/util/function/Predicate;)Z",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;stream()Ljava/util/stream/Stream;"),
            cancellable = true, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0, allow = 1)
    private void aco$containsInNativeBucket(Object input, Predicate<MekanismRecipe> test,
            CallbackInfoReturnable<Boolean> cir, Set<MekanismRecipe> candidates) {
        if (ACOConfig.enableKeyCounterEntryIteration() && test != null && candidates.getClass() == HashSet.class) {
            cir.setReturnValue(new MekanismRecipeBucketSearch<>(test).findIn((HashSet<MekanismRecipe>) candidates));
        }
    }
}
