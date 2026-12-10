package com.syaru.ae2craftingoptimizer.api;

import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.Set;
import net.minecraft.core.Direction;

/** The private push helpers of the AE2 pattern provider, reached through an invoker mixin. */
public interface ProviderAccess {
    Set<Direction> aco$activeSides();

    PatternProviderTarget aco$findAdapter(Direction side);

    /** AE2's own {@code addToSendList}: appends to the send list without setting its side. */
    void aco$appendToSendList(AEKey what, long amount);

    /**
     * Queues a remainder as {@code PatternProviderLogic.pushPattern} does: the send list's side is set to
     * {@code side} first, so AE2's {@code sendStacksOut} never meets a non-empty send list without a side.
     */
    default void aco$addToSendList(AEKey what, long amount, Direction side) {
        aco$setSendDirection(side);
        aco$appendToSendList(what, amount);
    }

    PatternProviderLogicHost aco$host();

    /** Whether the provider's send list still holds items ({@code isBusy}): no fast push may add to it. */
    boolean aco$sendsPending();

    /** The side the send list is delivered to; AE2 requires it whenever the send list holds items. */
    Direction aco$sendDirection();

    /** Sets the send list's side, as {@code PatternProviderLogic.pushPattern} does after a push. */
    void aco$setSendDirection(Direction side);

    /** The provider's grid node: AE2 pushes only while it is active. */
    IManagedGridNode aco$mainNode();

    /** AE2's {@code sendStacksOut}: delivers the send list to its side. */
    boolean aco$sendStacksOut();

    /** AE2's round robin index over the provider's targets. */
    int aco$roundRobin();

    void aco$setRoundRobin(int index);
}
