package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatSide;
import it.unimi.dsi.fastutil.ints.Int2LongLinkedOpenHashMap;

/**
 * The v3 flat form of an AE2 pattern. A pattern that v2 flattens (a pure processing pattern) keeps
 * v2's summed inputs and may run on the fast lane; any other pattern runs on the slow lane, where
 * AE2's own input extraction (substitutes, container items) decides, so its inputs here are only the
 * first choice of each slot. Outputs are summed per key. Ids are {@link KeyIndex#GLOBAL}'s.
 */
final class Flats {
    private Flats() {
    }

    static FlatPattern of(int patternId, IPatternDetails details) {
        com.syaru.ae2craftingoptimizer.runtime.FlatPattern v2 =
                com.syaru.ae2craftingoptimizer.runtime.FlatPattern.of(details);
        FlatSide inputs = v2 != null ? FlatSide.of(v2.keyIds(), v2.amounts()) : firstChoices(details);
        DispatchLane lane = v2 != null ? DispatchLane.FAST_BATCH : DispatchLane.SLOW_AE2;
        return new FlatPattern(patternId, inputs, outputs(details), lane);
    }

    private static FlatSide firstChoices(IPatternDetails details) {
        Int2LongLinkedOpenHashMap sums = new Int2LongLinkedOpenHashMap();
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] options = input.getPossibleInputs();
            if (options.length > 0) {
                add(sums, options[0], input.getMultiplier());
            }
        }
        return side(sums);
    }

    private static FlatSide outputs(IPatternDetails details) {
        Int2LongLinkedOpenHashMap sums = new Int2LongLinkedOpenHashMap();
        for (GenericStack output : details.getOutputs()) {
            add(sums, output, 1);
        }
        return side(sums);
    }

    private static void add(Int2LongLinkedOpenHashMap sums, GenericStack stack, long multiplier) {
        long amount = Math.multiplyExact(stack.amount(), multiplier);
        if (amount > 0) {
            sums.addTo(KeyIndex.GLOBAL.id(stack.what()), amount);
        }
    }

    private static FlatSide side(Int2LongLinkedOpenHashMap sums) {
        return FlatSide.of(sums.keySet().toIntArray(), sums.values().toLongArray());
    }
}
