package com.syaru.ae2craftingoptimizer.api;

/**
 * A grid's set of crafting providers (AE2's {@code NetworkCraftingProviders}), as a generation that
 * changes whenever a provider joins, leaves or changes its patterns.
 */
public interface ProviderGeneration {
    long aco$generation();
}
