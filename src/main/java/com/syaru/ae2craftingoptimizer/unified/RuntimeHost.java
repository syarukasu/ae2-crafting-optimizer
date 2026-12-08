package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;

/** A grid's crafting service carrying the grid's v3 runtime (the crafting service mixin). */
public interface RuntimeHost {
    GridRuntime<AEKey> aco$runtime();

    /** The generation of the grid's crafting providers (patterns and providers joining or leaving). */
    long aco$providerGeneration();

    /**
     * {@code insertIntoCpus} for the v3 jobs of a grid: what they take of {@code amount} (0 when the
     * runtime was never needed or no job awaits the key).
     */
    static long take(GridRuntime<AEKey> runtime, AEKey what, long amount, Actionable type) {
        if (runtime == null || amount <= 0 || runtime.jobs().size() == 0) {
            return 0;
        }
        return runtime.routeInsertIntoJobs(what, BigInteger.valueOf(amount), type == Actionable.SIMULATE)
                .longValue();
    }

    /** The provider generation of {@code grid}; a foreign crafting service has none and gives -1. */
    static long providerGeneration(IGrid grid) {
        return grid != null && grid.getCraftingService() instanceof RuntimeHost host ? host.aco$providerGeneration()
                : -1L;
    }

    /** The v3 runtime of {@code grid}, or null. */
    static GridRuntime<AEKey> of(IGrid grid) {
        return grid != null && grid.getCraftingService() instanceof RuntimeHost host ? host.aco$runtime() : null;
    }
}
