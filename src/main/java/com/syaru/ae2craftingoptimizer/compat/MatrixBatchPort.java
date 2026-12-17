package com.syaru.ae2craftingoptimizer.compat;

import appeng.crafting.pattern.AECraftingPattern;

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
    long aco$pushCopies(AECraftingPattern pattern, long copies, MatrixFeed feed);
}
