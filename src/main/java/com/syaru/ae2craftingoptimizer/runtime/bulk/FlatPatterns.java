package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.api.FlatPatternHolder;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.ints.Int2LongLinkedOpenHashMap;
import java.util.Arrays;

/**
 * The {@link FlatPattern#direct} form of AE2's plain processing patterns: one candidate per slot, no
 * container item, and pairwise distinct key types so that every key reaches its own handler of the target.
 * Built once per {@link KeyIndex#GLOBAL} generation and cached on the pattern object ({@link FlatPatternHolder}).
 */
public final class FlatPatterns {
    private static final boolean VETOED = ForeignMixins.patternVetoed(AEProcessingPattern.class);
    /** Marker cached on patterns that are not direct. */
    private static final FlatPattern NONE = FlatPattern.direct(FlatSide.of(new int[0], new long[0]),
            FlatSide.of(new int[] {0}, new long[] {1}));

    private final AEKey[] keys;
    private final long[] amounts;
    private int size;

    private FlatPatterns(int capacity) {
        keys = new AEKey[capacity];
        amounts = new long[capacity];
    }

    /** The direct form of {@code details} (detached from any pattern id), or null. Cached on the pattern. */
    public static FlatPattern of(IPatternDetails details) {
        boolean exact = details != null && details.getClass() == AEProcessingPattern.class;
        return exact && details instanceof FlatPatternHolder holder && !VETOED ? cached(holder, details) : null;
    }

    /**
     * The form cached on {@code holder}, built again when there is none or it was built under another generation of
     * {@link KeyIndex#GLOBAL} (its ids those of a server whose ids were released).
     */
    static FlatPattern cached(FlatPatternHolder holder, IPatternDetails details) {
        FlatPattern flat = holder.aco$flat();
        int generation = KeyIndex.GLOBAL.generation();
        if (flat == null || holder.aco$flatGeneration() != generation) {
            flat = build(details);
            holder.aco$flat(flat, generation);
        }
        return flat == NONE ? null : flat;
    }

    /** The outputs of {@code details}, summed per {@link KeyIndex#GLOBAL} id. */
    public static FlatSide outputs(IPatternDetails details) {
        Int2LongLinkedOpenHashMap sums = new Int2LongLinkedOpenHashMap();
        for (GenericStack output : details.getOutputs()) {
            long amount = output.amount();
            if (amount > 0) {
                sums.addTo(KeyIndex.GLOBAL.idOf(output.what()), amount);
            }
        }
        return FlatSide.of(sums.keySet().toIntArray(), sums.values().toLongArray());
    }

    static FlatPattern build(IPatternDetails details) {
        IPatternDetails.IInput[] inputs = details.getInputs();
        FlatPatterns sums = new FlatPatterns(inputs.length);
        for (IPatternDetails.IInput input : inputs) {
            if (!sums.add(input)) {
                return NONE;
            }
        }
        FlatSide outputs = outputs(details);
        return sums.size == 0 || !sums.distinctTypes() || outputs.count() == 0 ? NONE : sums.flat(outputs);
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

    private FlatPattern flat(FlatSide outputs) {
        int[] ids = new int[size];
        for (int i = 0; i < size; i++) {
            ids[i] = KeyIndex.GLOBAL.idOf(keys[i]);
        }
        return FlatPattern.direct(FlatSide.of(ids, Arrays.copyOf(amounts, size)), outputs);
    }

}
