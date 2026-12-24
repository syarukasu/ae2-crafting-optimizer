package com.syaru.ae2craftingoptimizer.v3.core;

import appeng.api.stacks.AEKey;
import java.util.Objects;

/**
 * The one flat form of a pattern (M5): inputs and outputs summed per key id, in their own {@link FlatSide}s.
 *
 * <p>Multiple input slots referencing the same {@code keyId} are merged ahead of time into one
 * {@link FlatSide} entry. Only {@link DispatchLane#FAST_BATCH} patterns are guaranteed to have exact
 * inputs; for {@link DispatchLane#SLOW_AE2} patterns the {@code BatchSink} resolves the real inputs
 * itself (substitutes, fuzzy matches, container items) exactly as AE2 does. A {@link #direct} pattern
 * (AE2's plain processing pattern: one candidate per slot, no container item, inputs of pairwise distinct
 * key types) may also be inserted whole through a verified direct sink; its key ids are
 * {@link KeyIndex#GLOBAL}'s.</p>
 */
public final class FlatPattern {
    /** The id of a flat form not yet bound to a pattern id (cached on the AE2 pattern itself). */
    public static final int DETACHED = -1;
    private final int patternId;
    private final FlatSide inputs;
    private final FlatSide outputs;
    private final DispatchLane lane;
    private final boolean direct;

    /**
     * Constructs a flattened pattern that no direct sink takes.
     *
     * @param patternId dense pattern identifier
     * @param inputs merged inputs per single execution
     * @param outputs merged outputs per single execution (primary output at index 0)
     * @param lane fast/slow dispatch classification
     */
    public FlatPattern(final int patternId, final FlatSide inputs, final FlatSide outputs, final DispatchLane lane) {
        this.patternId = patternId;
        this.inputs = Objects.requireNonNull(inputs, "inputs");
        this.outputs = Objects.requireNonNull(outputs, "outputs");
        this.lane = Objects.requireNonNull(lane, "lane");
        this.direct = false;
        if (outputs.count() == 0) {
            throw new IllegalArgumentException("a pattern needs at least one output");
        }
    }

    private FlatPattern(final FlatPattern shape, final int patternId, final boolean direct) {
        this.patternId = patternId;
        this.inputs = shape.inputs;
        this.outputs = shape.outputs;
        this.lane = shape.lane;
        this.direct = direct;
    }

    /** The flat form of a plain processing pattern: exact inputs a direct sink may take whole. */
    public static FlatPattern direct(final FlatSide inputs, final FlatSide outputs) {
        return new FlatPattern(new FlatPattern(DETACHED, inputs, outputs, DispatchLane.FAST_BATCH), DETACHED, true);
    }

    /** This form bound to {@code id}. */
    public FlatPattern withId(final int id) {
        return new FlatPattern(this, id, this.direct);
    }

    /** This form of a pattern whose slots take more than their listed key: AE2's own choice of inputs decides, copy by copy. */
    public FlatPattern loose() {
        final int[] keys = new int[this.inputs.count()];
        final long[] amounts = new long[keys.length];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = this.inputs.keyId(i);
            amounts[i] = this.inputs.amount(i);
        }
        return new FlatPattern(this.patternId, FlatSide.of(keys, amounts, false), this.outputs, DispatchLane.SLOW_AE2);
    }

    public int patternId() {
        return this.patternId;
    }

    public DispatchLane lane() {
        return this.lane;
    }

    /** Whether a verified direct sink may take whole copies (see the class comment). */
    public boolean direct() {
        return this.direct;
    }

    /** Whether every input slot takes exactly its one key (see {@link FlatSide#exact}). */
    public boolean exactInputs() {
        return this.inputs.exact();
    }

    public int inputCount() {
        return this.inputs.count();
    }

    public int inputKeyId(final int index) {
        return this.inputs.keyId(index);
    }

    /** The AE key of input {@code index}, through {@link KeyIndex#GLOBAL}. */
    public AEKey inputKey(final int index) {
        return KeyIndex.GLOBAL.keyOf(this.inputs.keyId(index));
    }

    public long inputPerExec(final int index) {
        return this.inputs.amount(index);
    }

    public int outputCount() {
        return this.outputs.count();
    }

    public int outputKeyId(final int index) {
        return this.outputs.keyId(index);
    }

    public long outputPerExec(final int index) {
        return this.outputs.amount(index);
    }

    public int primaryOutputKeyId() {
        return this.outputs.keyId(0);
    }

    public long primaryOutputPerExec() {
        return this.outputs.amount(0);
    }

    /** AE power of one push of a {@link #direct} pattern, as {@code CraftingCpuHelper.calculatePatternPower}. */
    public double power() {
        double sum = 0;
        for (int i = 0; i < inputCount(); i++) {
            sum += (double) inputPerExec(i) / (double) inputKey(i).getAmountPerOperation();
        }
        return sum;
    }
}
