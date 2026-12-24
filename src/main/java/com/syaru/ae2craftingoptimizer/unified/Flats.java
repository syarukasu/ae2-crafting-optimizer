package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.runtime.bulk.FlatPatterns;
import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.ints.Int2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;

/**
 * The flat form of an AE2 pattern. A plain processing pattern takes its cached direct form
 * ({@link FlatPatterns}) and may run on the fast lane, also through a direct sink; any other pattern runs
 * on the slow lane, where AE2's own input extraction (substitutes, container items) decides, so its inputs here are only the
 * first choice of each slot. They are exact (each slot takes only its one key) for AE2's processing
 * patterns, whose inputs match one key exactly, and for AE2's crafting patterns that allow no
 * substitutes and leave no container item; any other pattern (crafting with substitutes or remainders,
 * modded patterns) is not. A pattern with exact inputs may also take the fast lane, where only a
 * contract 3 adapter can claim it (a direct sink needs the direct form). Outputs are summed per key. Ids
 * are {@link KeyIndex#GLOBAL}'s.
 */
final class Flats {
    private Flats() {
    }

    static FlatPattern of(int patternId, IPatternDetails details) {
        FlatPattern direct = FlatPatterns.of(details);
        if (direct != null) {
            return direct.withId(patternId);
        }
        FlatSide inputs = firstChoices(details);
        DispatchLane lane = inputs.exact() ? DispatchLane.FAST_BATCH : DispatchLane.SLOW_AE2;
        return new FlatPattern(patternId, inputs, FlatPatterns.outputs(details), lane);
    }

    private static FlatSide firstChoices(IPatternDetails details) {
        Int2LongLinkedOpenHashMap sums = new Int2LongLinkedOpenHashMap();
        boolean exact = details.getClass() == AEProcessingPattern.class || plainCrafting(details);
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] options = input.getPossibleInputs();
            exact &= options.length == 1 && input.getRemainingKey(options[0].what()) == null;
            if (options.length > 0) {
                add(sums, options[0], input.getMultiplier());
            }
        }
        return FlatSide.of(sums.keySet().toIntArray(), sums.values().toLongArray(), exact);
    }

    /**
     * What one craft of {@code details} gives back of its own inputs: the outputs and the containers its slots' first
     * choices leave, of the keys {@code flat} takes.
     */
    static FlatSide returned(IPatternDetails details, FlatPattern flat) {
        Int2LongOpenHashMap gives = new Int2LongOpenHashMap();
        for (int i = 0; i < flat.outputCount(); i++) {
            gives.addTo(flat.outputKeyId(i), flat.outputPerExec(i));
        }
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] options = input.getPossibleInputs();
            AEKey left = options.length == 0 ? null : input.getRemainingKey(options[0].what());
            if (left != null) {
                gives.addTo(KeyIndex.GLOBAL.idOf(left), input.getMultiplier());
            }
        }
        Int2LongLinkedOpenHashMap back = new Int2LongLinkedOpenHashMap();
        for (int i = 0; i < flat.inputCount(); i++) {
            long amount = gives.get(flat.inputKeyId(i));
            if (amount > 0L) {
                back.put(flat.inputKeyId(i), amount);
            }
        }
        return FlatSide.of(back.keySet().toIntArray(), back.values().toLongArray());
    }

    /** An AE2 crafting pattern without substitutes: each slot then accepts its one listed key only. */
    private static boolean plainCrafting(IPatternDetails details) {
        return details.getClass() == AECraftingPattern.class && !((AECraftingPattern) details).canSubstitute;
    }

    private static void add(Int2LongLinkedOpenHashMap sums, GenericStack stack, long multiplier) {
        long amount = Math.multiplyExact(stack.amount(), multiplier);
        if (amount > 0) {
            sums.addTo(KeyIndex.GLOBAL.idOf(stack.what()), amount);
        }
    }
}
