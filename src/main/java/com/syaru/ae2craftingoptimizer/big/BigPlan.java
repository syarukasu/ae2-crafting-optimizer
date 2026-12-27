package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Map;

/**
 * An exact crafting plan: AE2's {@code CraftingPlan} fields with BigInteger amounts, the crafting storage bytes, and
 * whether AE2 could hold and run the same plan with long arithmetic ({@link #LONG_SAFE}). {@code ae2Bytes} is the byte
 * count saturated at the largest long.
 */
public record BigPlan(AEKey what, BigInteger amount, BigInteger bytes, long ae2Bytes, int flags, Items items) {
    public static final int SIMULATION = 1;
    public static final int MULTIPLE_PATHS = 2;
    /** Every amount AE2 would compute for this plan fits a long, bytes included. */
    public static final int LONG_SAFE = 4;
    /** The subset stock snapshot was taken under an older provider generation: plan again on a new one. */
    public static final int STALE = 16;
    /** The order was cancelled while it was planned (its planner thread was interrupted); no amounts are known. */
    public static final int CANCELLED = 32;

    /**
     * Used, emitted and missing amounts, pattern crafts, what the requested item's own crafts take from the level below
     * (what staging prepares when even one craft is beyond a long), and what each crafted pattern's input slots take
     * in all, per key in items: the job's crafts of that pattern take no more of a key in a slot than that. Of
     * a tool a craft leaves worn it is how often the slot takes one of that kind, worn however far, as an amount below zero.
     */
    public record Items(BigCounter used, BigCounter emitted, BigCounter missing,
            Map<IPatternDetails, BigInteger> crafts, BigCounter rootNeeds, Map<IPatternDetails, BigCounter[]> slots) {
    }

    static BigPlan cancelled(AEKey what, BigInteger amount) {
        return unknown(what, amount, CANCELLED);
    }

    static BigPlan stale(AEKey what, BigInteger amount) {
        return unknown(what, amount, STALE);
    }

    private static BigPlan unknown(AEKey what, BigInteger amount, int flag) {
        BigCounter none = new BigCounter();
        return new BigPlan(what, amount, BigInteger.ZERO, 0, flag, new Items(none, none, none, Map.of(), none, Map.of()));
    }

    public boolean is(int flag) {
        return (flags & flag) != 0;
    }

    /** Whether the plan's amounts are known: not cancelled, not a stale snapshot's mark. */
    public boolean known() {
        return (flags & (CANCELLED | STALE)) == 0;
    }
}
