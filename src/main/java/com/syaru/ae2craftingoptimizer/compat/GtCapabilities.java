package com.syaru.ae2craftingoptimizer.compat;

import com.gregtechceu.gtceu.api.capability.recipe.EURecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import java.util.Map;

/**
 * GT uses a reference map. Scan its sparse key set only on a membership change, even if the
 * replacement kept the same size. Cache no inventories, predicate results or recipe choices.
 */
public final class GtCapabilities {
    private static final RecipeCapability<?>[] CUSTOM = new RecipeCapability<?>[0];

    private GtCapabilities() {
    }

    /** A single capability has no ordering ambiguity. For several, only audited pure checks qualify. */
    public static RecipeCapability<?>[] refresh(Map<RecipeCapability<?>, ?> live, RecipeCapability<?>[] previous) {
        if (previous == CUSTOM || matches(live, previous)) {
            return previous;
        }
        RecipeCapability<?>[] keys = live.keySet().toArray(RecipeCapability<?>[]::new);
        if (keys.length > 1 && !builtIn(keys)) {
            return CUSTOM;
        }
        return keys;
    }

    static boolean matches(Map<?, ?> live, Object[] keys) {
        if (keys == null || live.size() != keys.length) {
            return false;
        }
        for (Object key : keys) {
            if (!live.containsKey(key)) {
                return false;
            }
        }
        return true;
    }

    private static boolean builtIn(RecipeCapability<?>[] keys) {
        for (RecipeCapability<?> key : keys) {
            Class<?> type = key.getClass();
            if (type != ItemRecipeCapability.class && type != FluidRecipeCapability.class
                    && type != EURecipeCapability.class) {
                return false;
            }
        }
        return true;
    }

    public static boolean bypass(RecipeCapability<?>[] keys) {
        for (RecipeCapability<?> key : keys) {
            if (key.shouldBypassDistinct()) {
                return true;
            }
        }
        return false;
    }
}
