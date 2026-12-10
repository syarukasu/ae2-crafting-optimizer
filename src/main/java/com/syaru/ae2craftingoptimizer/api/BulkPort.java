package com.syaru.ae2craftingoptimizer.api;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.BulkTargets;
import com.syaru.ae2craftingoptimizer.runtime.ProviderBulk;
import net.minecraft.core.Direction;

/**
 * A pattern provider that takes a whole batch of one pattern in one call ({@link ProviderBulk}): AE2's
 * own {@code PatternProviderLogic} and the subclasses that keep its push (a mixin), or a stand-in in
 * fixtures. The port answers for the gates of AE2's {@code pushPattern} and for the provider's state
 * after a push.
 */
public interface BulkPort {
    /**
     * Whether a bulk push of {@code details} may start: everything AE2's {@code pushPattern} requires
     * (empty send list, active node, the pattern listed, no crafting lock), blocking mode off, a lock
     * mode that never locks on a push, no crafting machine beside it, and a pattern whose external push
     * is AE2's plain one. Otherwise the provider keeps AE2's own push.
     */
    boolean aco$bulkReady(IPatternDetails details, long tick);

    /** The provider's targets in server tick {@code tick}, resolved at most once in it. */
    BulkTargets aco$bulkTargets(long tick);

    /** AE2's round robin index: where the provider's next push starts among its targets. */
    int aco$bulkRotation();

    /** Whether the provider's send list holds items (AE2's {@code isBusy}). */
    boolean aco$bulkBusy();

    /** Queues what a target did not take, on that target's side, as AE2's push does. */
    void aco$bulkQueue(AEKey what, long amount, Direction side);

    /**
     * Ends a bulk push as AE2 ends each push: crafting lock reset, send direction set to the last target
     * pushed, send list sent out, and the round robin moved {@code advance} targets on.
     */
    void aco$bulkPushed(Direction side, int advance);
}
