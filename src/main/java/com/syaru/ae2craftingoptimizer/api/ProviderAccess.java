package com.syaru.ae2craftingoptimizer.api;

import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.Set;
import net.minecraft.core.Direction;

/** The private push helpers of the AE2 pattern provider, reached through an invoker mixin. */
public interface ProviderAccess {
    Set<Direction> aco$activeSides();

    PatternProviderTarget aco$findAdapter(Direction side);

    void aco$addToSendList(AEKey what, long amount);

    PatternProviderLogicHost aco$host();

    /** Whether the provider's send list still holds items ({@code isBusy}): no fast push may add to it. */
    boolean aco$sendsPending();
}
