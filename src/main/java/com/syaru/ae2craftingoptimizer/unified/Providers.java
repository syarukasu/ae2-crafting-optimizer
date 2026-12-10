package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.me.service.CraftingService;
import java.util.List;

/** Where a v3 job finds the providers of a pattern on its CPU's grid. */
@FunctionalInterface
public interface Providers {
    /**
     * AE2's provider list of the grid's crafting service, in AE2's order; a crafting service that is a
     * {@code Providers} itself lists its own.
     */
    Providers AE2 = (grid, details) -> {
        Object service = grid.getCraftingService();
        if (service instanceof CraftingService crafting) {
            return crafting.getProviders(details);
        }
        return service instanceof Providers own ? own.of(grid, details) : List.of();
    };

    Iterable<ICraftingProvider> of(IGrid grid, IPatternDetails details);
}
