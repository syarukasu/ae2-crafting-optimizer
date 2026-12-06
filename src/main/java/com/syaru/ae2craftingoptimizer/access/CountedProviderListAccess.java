package com.syaru.ae2craftingoptimizer.access;

import appeng.api.networking.crafting.ICraftingProvider;
import java.util.List;

/** Structural eligibility from AE2's provider table without advancing its round-robin iterator. */
public interface CountedProviderListAccess {
    List<ICraftingProvider> aco$copyProviderOrderWithoutRotation();
    int aco$countedProviderCount();

    /** A full pass consumes exactly one revolution of this list. */
    default List<ICraftingProvider> aco$certifiedProviderLap() { return null; }
}
