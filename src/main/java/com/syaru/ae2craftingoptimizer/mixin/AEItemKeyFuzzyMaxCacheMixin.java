package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEItemKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Caches the fuzzy search bound of an {@link AEItemKey} ({@code getReadOnlyStack().getMaxDamage()}). The key
 * and its stack (item, tag, capabilities) are immutable, so the bound is computed once per key instead of at
 * every {@code KeyCounter} fuzzy lookup, where mods' durability hooks (stream pipelines, tag parsing) ran for
 * every stack. The first answer is AE2's own; a racing first call on two threads computes the same value.
 */
@Mixin(value = AEItemKey.class, remap = false)
public abstract class AEItemKeyFuzzyMaxCacheMixin {
    @Unique
    private static final int ACO_UNSET = Integer.MIN_VALUE;

    @Unique
    private int aco$fuzzyMax = ACO_UNSET;

    @Inject(method = "getFuzzySearchMaxValue", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$cachedFuzzyMax(CallbackInfoReturnable<Integer> cir) {
        if (aco$fuzzyMax != ACO_UNSET) {
            cir.setReturnValue(aco$fuzzyMax);
        }
    }

    @Inject(method = "getFuzzySearchMaxValue", at = @At("RETURN"), require = 1)
    private void aco$storeFuzzyMax(CallbackInfoReturnable<Integer> cir) {
        aco$fuzzyMax = cir.getReturnValueI();
    }
}
