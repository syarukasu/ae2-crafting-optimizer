package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import java.util.List;
import java.util.function.Function;

/** The provider lists of one {@code executeCrafting} pass and the provider steps owed to AE2's round robin. */
final class PassTasks {
    private final CursorDebt debt = new CursorDebt();
    private Function<IPatternDetails, ? extends Iterable<?>> providers = details -> List.of();

    /** Pass start; {@code providerLists} is {@code CraftingService.getProviders}. */
    void reset(Function<IPatternDetails, ? extends Iterable<?>> providerLists) {
        providers = providerLists;
        debt.providers(providerLists);
    }

    /** The provider steps owed for tasks the loop left out for lack of stock. */
    CursorDebt debt() {
        return debt;
    }

    /**
     * Whether every provider of {@code pattern} is busy ({@code ICraftingProvider.isBusy}) or refused it
     * in this tick: a whole round of the provider cycle that can only end the same way.
     */
    boolean saturated(IPatternDetails pattern, PushRefusals refusals) {
        boolean all = true;
        int count = 0;
        for (Object provider : providers.apply(pattern)) {
            count++;
            all &= provider instanceof ICraftingProvider craftingProvider
                    && (craftingProvider.isBusy() || refusals.isRejected(provider, pattern));
        }
        return all && count > 0;
    }
}
