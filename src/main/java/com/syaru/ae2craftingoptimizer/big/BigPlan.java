package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Map;

/**
 * An exact crafting plan: AE2's {@code CraftingPlan} fields with BigInteger amounts, AE2's own byte
 * count, and whether AE2 could compute and run the same plan with long arithmetic. {@code bytes} is
 * AE2's count for a long-safe plan (AE2 sums bytes as a double) and the exact count otherwise.
 */
public record BigPlan(AEKey what, BigInteger amount, BigInteger bytes, long ae2Bytes, int flags, Items items) {
    public static final int SIMULATION = 1;
    public static final int MULTIPLE_PATHS = 2;
    /** Every amount AE2 would compute for this plan fits a long, bytes included. */
    public static final int LONG_SAFE = 4;
    /** The plan needed more steps than allowed; no amounts are known. */
    public static final int TOO_COMPLEX = 8;
    /** The subset stock snapshot was taken under an older provider generation: plan again on a new one. */
    public static final int STALE = 16;
    /** The order was cancelled while it was planned (its planner thread was interrupted); no amounts are known. */
    public static final int CANCELLED = 32;

    /**
     * Used, emitted and missing amounts, pattern crafts, and what the requested item's own crafts take
     * from the level below (what staging prepares when even one craft is beyond a long).
     */
    public record Items(BigCounter used, BigCounter emitted, BigCounter missing,
            Map<IPatternDetails, BigInteger> crafts, BigCounter rootNeeds) {
    }

    static BigPlan tooComplex(AEKey what, BigInteger amount) {
        return unknown(what, amount, TOO_COMPLEX);
    }

    static BigPlan cancelled(AEKey what, BigInteger amount) {
        return unknown(what, amount, CANCELLED);
    }

    static BigPlan stale(AEKey what, BigInteger amount) {
        return unknown(what, amount, STALE);
    }

    private static BigPlan unknown(AEKey what, BigInteger amount, int flag) {
        BigCounter none = new BigCounter();
        return new BigPlan(what, amount, BigInteger.ZERO, 0, flag, new Items(none, none, none, Map.of(), none));
    }

    public boolean is(int flag) {
        return (flags & flag) != 0;
    }

    /** Whether the plan's amounts are known: not too complex, not cancelled, not a stale snapshot's mark. */
    public boolean known() {
        return (flags & (TOO_COMPLEX | CANCELLED | STALE)) == 0;
    }
}
