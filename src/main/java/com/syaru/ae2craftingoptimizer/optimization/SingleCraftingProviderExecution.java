package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingJobAccess;

/** Shared provider-acceptance boundary. Input ownership and accounting stay with the caller. */
public final class SingleCraftingProviderExecution {
    private SingleCraftingProviderExecution() {}

    public static boolean isOwnedByExactExecution(Object job) {
        return job instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob();
    }

    public static boolean push(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        return provider.pushPattern(pattern, inputs);
    }
}
