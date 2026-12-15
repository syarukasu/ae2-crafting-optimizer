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

    /**
     * Used, emitted and missing amounts, pattern crafts, and what the requested item's own crafts take
     * from the level below (what staging prepares when even one craft is beyond a long).
     */
    public record Items(BigCounter used, BigCounter emitted, BigCounter missing,
            Map<IPatternDetails, BigInteger> crafts, BigCounter rootNeeds) {
    }

    public boolean is(int flag) {
        return (flags & flag) != 0;
    }
}
