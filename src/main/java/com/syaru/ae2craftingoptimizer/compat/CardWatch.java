package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.networking.IGridNode;

/**
 * Counts how often the tear cards in a grid's providers changed ({@link TearCards#stamp}): one put in, taken out or
 * changed changes what the provider's patterns take, as a change of the provider would. The cards are read twice a second
 * at most; AE2 Utility itself reads a provider's cards once a second.
 */
public final class CardWatch {
    private static final long TICKS = 10L;
    private long read;
    private long cards;
    private long changes;

    /** The changes so far, the cards in the providers of {@code nodes} read again if it is time. */
    public long changes(Iterable<IGridNode> nodes, long tick) {
        if (tick < read || tick - read >= TICKS) {
            read = tick;
            long now = TearCards.stamp(nodes);
            changes += now == cards ? 0L : 1L;
            cards = now;
        }
        return changes;
    }
}
