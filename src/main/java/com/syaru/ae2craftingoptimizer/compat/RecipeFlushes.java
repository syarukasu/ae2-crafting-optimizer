package com.syaru.ae2craftingoptimizer.compat;

/**
 * Added to Mekanism's recipe type by {@code MekRecipeFlushMixin}, whose hook on {@code MekanismRecipeType.clearCache}
 * drops {@link FactoryInputs}' answers whenever Mekanism drops its recipe caches: the sign {@link FactoryInputs} reads
 * before it keeps any answer.
 */
public interface RecipeFlushes {
}
