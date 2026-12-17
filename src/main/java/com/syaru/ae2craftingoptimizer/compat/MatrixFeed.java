package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.runtime.CraftingSlots;

/**
 * The slow-lane side of a {@link MatrixBatchPort} push: the one choice of inputs every copy of it carries,
 * and the receipt each copy is reported to, as for AE2's own {@code pushPattern} per copy.
 */
public interface MatrixFeed {
    /**
     * The pattern's grid layout when every input slot of a copy holds exactly its row's key, as many as the
     * row's cells and nothing else (the inputs AE2's fill consumes to the last unit); null otherwise.
     */
    CraftingSlots exactGrid();

    /** Whether a copy leaves container items (buckets, tools) behind. */
    boolean leavesContainers();

    /** Fresh per-slot inputs of one copy, as AE2's {@code pushPattern} receives them. */
    KeyCounter[] rows();

    /** A copy is about to be handed over: should the matrix throw, it is stranded whole. */
    void handing();

    /** The matrix took the copy in flight ({@code true}) or refused it. */
    void handed(boolean took);
}
