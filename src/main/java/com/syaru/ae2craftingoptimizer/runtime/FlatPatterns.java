package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AEProcessingPattern;
import java.util.Arrays;

/** Builds {@link FlatPattern}s; package-private helper of {@link FlatPattern#of}. */
final class FlatPatterns {
    private static final boolean VETOED = ForeignMixins.patternVetoed(AEProcessingPattern.class);

    private final AEKey[] keys;
    private final long[] amounts;
    private int size;

    private FlatPatterns(int capacity) {
        keys = new AEKey[capacity];
        amounts = new long[capacity];
    }

    static boolean vetoed() {
        return VETOED;
    }

    static FlatPattern build(IPatternDetails details) {
        IPatternDetails.IInput[] inputs = details.getInputs();
        FlatPatterns sums = new FlatPatterns(inputs.length);
        for (IPatternDetails.IInput input : inputs) {
            if (!sums.add(input)) {
                return FlatPattern.NONE;
            }
        }
        return sums.size == 0 || !sums.distinctTypes() ? FlatPattern.NONE : sums.flat();
    }

    /** Adds one slot; false when it has alternatives, a container item or an unusable amount. */
    private boolean add(IPatternDetails.IInput input) {
        GenericStack[] options = input.getPossibleInputs();
        if (options.length != 1 || input.getRemainingKey(options[0].what()) != null) {
            return false;
        }
        long amount = scaled(options[0].amount(), input.getMultiplier());
        return amount > 0 && add(options[0].what(), amount);
    }

    private boolean add(AEKey key, long amount) {
        for (int i = 0; i < size; i++) {
            if (keys[i].equals(key)) {
                amounts[i] += amount;
                return amounts[i] > 0;
            }
        }
        keys[size] = key;
        amounts[size] = amount;
        size++;
        return true;
    }

    private static long scaled(long amount, long multiplier) {
        long high = Math.multiplyHigh(amount, multiplier);
        long low = amount * multiplier;
        return high == 0 && low >= 0 ? low : -1;
    }

    private boolean distinctTypes() {
        for (int i = 0; i < size; i++) {
            if (sharesType(i)) {
                return false;
            }
        }
        return true;
    }

    private boolean sharesType(int index) {
        for (int j = index + 1; j < size; j++) {
            if (keys[index].getType() == keys[j].getType()) {
                return true;
            }
        }
        return false;
    }

    private FlatPattern flat() {
        int[] ids = new int[size];
        for (int i = 0; i < size; i++) {
            ids[i] = KeyIndex.GLOBAL.id(keys[i]);
        }
        return new FlatPattern(ids, Arrays.copyOf(amounts, size), Arrays.copyOf(keys, size));
    }
}
