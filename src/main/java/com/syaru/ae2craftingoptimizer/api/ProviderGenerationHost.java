package com.syaru.ae2craftingoptimizer.api;

/** A grid's crafting service, as far as it knows the generation of its providers ({@link ProviderGeneration}). */
public interface ProviderGenerationHost {
    /** The generation of the grid's crafting providers (patterns and providers joining or leaving). */
    long aco$providerGeneration();
}
