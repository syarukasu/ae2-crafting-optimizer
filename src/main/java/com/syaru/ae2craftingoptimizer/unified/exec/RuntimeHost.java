package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.hooks.ticking.TickHandler;
import com.syaru.ae2craftingoptimizer.api.ProviderGenerationHost;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;

/** A grid's crafting service carrying the grid's v3 runtime (the crafting service mixin). */
public interface RuntimeHost extends ProviderGenerationHost {
    GridRuntime<AEKey> aco$runtime();

    /**
     * {@code insertIntoCpus} for the v3 jobs of a grid: what they take of {@code amount} (0 when the
     * runtime was never needed or no job awaits the key).
     */
    static long take(GridRuntime<AEKey> runtime, AEKey what, long amount, Actionable type) {
        if (runtime == null || amount <= 0 || runtime.jobs().size() == 0) {
            return 0;
        }
        boolean simulate = type == Actionable.SIMULATE;
        return TearCards.arriving() ? runtime.routeStandInLong(what, amount, simulate, id -> stands(id, what))
                : runtime.routeInsertLong(what, amount, simulate);
    }

    private static boolean stands(int awaited, AEKey arrived) {
        AEKey expected = KeyIndex.GLOBAL.keyOf(awaited);
        return expected != null && TearCards.stands(expected, arrived);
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

    /** The server tick now. */
    static long now() {
        return TickHandler.instance().getCurrentTick();
    }
}
