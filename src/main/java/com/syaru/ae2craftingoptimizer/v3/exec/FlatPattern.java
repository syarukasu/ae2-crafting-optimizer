package com.syaru.ae2craftingoptimizer.v3.exec;

import java.util.Objects;

/**
 * Pre-aggregated immutable pattern representation for O(1) batch calculation (M5).
 *
 * <p>Multiple input slots referencing the same {@code keyId} are merged ahead of time into one
 * {@link FlatSide} entry. Only {@link DispatchLane#FAST_BATCH} patterns are guaranteed to have exact
 * inputs; for {@link DispatchLane#SLOW_AE2} patterns the {@link BatchSink} resolves the real inputs
 * itself (substitutes, fuzzy matches, container items) exactly as AE2 does.</p>
 */
public final class FlatPattern {
    private final int patternId;
    private final FlatSide inputs;
    private final FlatSide outputs;
    private final DispatchLane lane;

    /**
     * Constructs a flattened pattern.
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
        if (outputs.count() == 0) {
            throw new IllegalArgumentException("a pattern needs at least one output");
        }
    }

    public int patternId() {
        return this.patternId;
    }

    public DispatchLane lane() {
        return this.lane;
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
}
