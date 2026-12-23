package com.syaru.ae2craftingoptimizer.big;

import java.util.BitSet;

/**
 * How a plan is made again after a pass that cannot be run or falls short ({@link RecipeVm}): the loop gifts a pass may
 * not count on ({@link RecipeLoops}), the order's patterns a pass may not give demand to (AE2 tries an order's patterns
 * in turn and drops one that cannot make it), and whether a pass counts a key's loops before its stock.
 */
final class RecipeTrials {
    private final BitSet banned = new BitSet();
    private final BitSet dropped = new BitSet();
    private boolean loopFirst;

    /** Whether passes may not count on loop gift {@code gift}. */
    boolean banned(int gift) {
        return banned.get(gift);
    }

    /** Bans the loop gifts in {@code gifts}; whether any was not banned yet. */
    boolean ban(BitSet gifts) {
        BitSet fresh = (BitSet) gifts.clone();
        fresh.andNot(banned);
        banned.or(fresh);
        return !fresh.isEmpty();
    }

    /** Whether passes may not give demand to {@code proc}. */
    boolean dropped(int proc) {
        return dropped.get(proc);
    }

    /** Drops {@code proc} until {@link #restore}. */
    void drop(int proc) {
        dropped.set(proc);
    }

    /** Gives every dropped process back. */
    void restore() {
        dropped.clear();
    }

    /** Whether this attempt is a retry: an order's pattern dropped, or loops counted first. */
    boolean retrying() {
        return loopFirst || !dropped.isEmpty();
    }

    /** Whether passes count a key's loops before its stock. */
    boolean loopFirst() {
        return loopFirst;
    }

    void loopFirst(boolean first) {
        loopFirst = first;
    }
}
