package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.api.FlatPatternHolder;

/**
 * The inputs of a pure processing pattern, summed per key: one candidate per slot, no container
 * item, and pairwise distinct key types so that every key reaches its own handler of the target.
 * Ids come from {@link KeyIndex#GLOBAL}.
 */
public record FlatPattern(int[] keyIds, long[] amounts, AEKey[] keys) {
    /** Marker cached on patterns that are not flat. */
    public static final FlatPattern NONE = new FlatPattern(new int[0], new long[0], new AEKey[0]);

    /** The flat form of {@code details}, or null. Cached on the pattern object. */
    public static FlatPattern of(IPatternDetails details) {
        boolean exact = details != null && details.getClass() == AEProcessingPattern.class;
        return exact && details instanceof FlatPatternHolder holder && !FlatPatterns.vetoed() ? cached(holder, details)
                : null;
    }

    private static FlatPattern cached(FlatPatternHolder holder, IPatternDetails details) {
        FlatPattern flat = holder.aco$flat();
        if (flat == null) {
            flat = FlatPatterns.build(details);
            holder.aco$flat(flat);
        }
        return flat == NONE ? null : flat;
    }

    /** AE power of one push, as {@code CraftingCpuHelper.calculatePatternPower}. */
    public double power() {
        double sum = 0;
        for (int i = 0; i < keys.length; i++) {
            sum += (double) amounts[i] / (double) keys[i].getAmountPerOperation();
        }
        return sum;
    }

    /** The largest amount of a single output of {@code details}, used to bound replay counts. */
    public static long maxOutput(IPatternDetails details) {
        long max = 1;
        for (GenericStack output : details.getOutputs()) {
            max = Math.max(max, output.amount());
        }
        return max;
    }
}
