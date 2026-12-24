package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;

/**
 * Fixture access to the contract 3 seams of the fast lane: a provider's cached binding as the
 * executor builds it, and the batch limit and all-or-nothing push the executor runs through it.
 */
public final class SpiProbe {
    private SpiProbe() {
    }

    /** Whether a binding of {@code provider} for {@code details} takes whole batches. */
    public static boolean eligible(ICraftingProvider provider, IPatternDetails details) {
        return new BindingEntry(provider, details).isFastEligible();
    }

    /** The executions the claiming adapter takes now, at most {@code max}. */
    public static long limit(ICraftingProvider provider, IPatternDetails details, long max) {
        return SpiBatches.limit(new BindingEntry(provider, details), details, null, max);
    }

    /** Whether the claiming adapter prepared and committed all {@code count} executions. */
    public static boolean push(ICraftingProvider provider, IPatternDetails details, long count) {
        return SpiBatches.push(new BindingEntry(provider, details), details, null, count);
    }
}
