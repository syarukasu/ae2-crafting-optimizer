package com.syaru.ae2craftingoptimizer.api;

/**
 * Where the round robin over the providers of one pattern stands, kept with the grid's list of them (AE2's {@code
 * CraftingProviderList}), as AE2 keeps its cycle: every order of the pattern goes on where the one before stopped. A list
 * that changes starts anew.
 */
public interface ProviderCycle {
    /** The provider the next copy is offered to first, or null: the list's first. */
    Object aco$next();

    void aco$next(Object provider);
}
