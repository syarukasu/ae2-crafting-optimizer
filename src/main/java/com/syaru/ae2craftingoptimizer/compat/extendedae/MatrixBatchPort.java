package com.syaru.ae2craftingoptimizer.compat.extendedae;

import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;

/**
 * An ExtendedAE assembler matrix pattern core that takes a whole slow-lane batch of one crafting pattern in
 * one call ({@code ProviderPort.MATRIX_BATCH}): {@code MatrixBatchMixin} before ExtendedAE 1.4.17, whose
 * crafting threads fill their grids from the inputs, and {@code MatrixNativeBatchMixin} from 1.4.17, whose
 * threads fill them from ExtendedAE's own recipe cache. Either leaves the matrix exactly as one call of its
 * {@code pushPattern} per copy would, until the first copy it refuses; the matrix's threads, speed cores,
 * power, output buffer and container items stay ExtendedAE's own.
 */
public interface MatrixBatchPort {
    /** What {@link #aco$pushCopies} returns when it pushed nothing and the copies go one by one instead. */
    long UNSUPPORTED = -1L;

    /** Whether the batch may serve this matrix at all: no foreign mixin on a class whose push it reproduces. */
    boolean aco$batchReady();

    /**
     * Hands up to {@code copies} copies of {@code pattern} to the matrix as successive {@code pushPattern}
     * calls would, stopping at the first one refused; reports each copy to {@code feed} as it goes. Returns
     * the copies taken, or {@link #UNSUPPORTED} before any copy when the batch does not apply (container
     * items, substituted or other inputs than the pattern's own keys).
     */
    long aco$pushCopies(AECraftingPattern pattern, long copies, Feed feed);

    /**
     * The slow-lane side of a {@link MatrixBatchPort} push: the one choice of inputs every copy of it carries,
     * and the receipt each copy is reported to, as for AE2's own {@code pushPattern} per copy.
     */
    interface Feed {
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
}
