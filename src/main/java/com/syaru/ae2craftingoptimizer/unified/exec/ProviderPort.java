package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalBatch;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalPort;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixBatchPort;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixViews;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.runtime.bulk.BulkPort;
import com.syaru.ae2craftingoptimizer.runtime.bulk.RepeatPort;

/**
 * How one provider takes a push, decided once per push (never per copy). The fast lane pushes whole batches
 * of exact inputs ({@link #fast}); the slow lane pushes the copies one choice of inputs covers
 * ({@link #slow}, {@link PushStep}).
 */
enum ProviderPort {
    /** API v5 contract 3 ({@code AcoBatchTargetSpi}): whole batches through the adapter's own target. */
    SPI,
    /** A verified direct sink beside an AE2 pattern provider: whole copies of a direct pattern. */
    DIRECT,
    /**
     * An AdvancedAE provider ({@link AdvDirectionalPort}) ready for a processing pattern, directional or into each
     * target's default face: the whole copies that surely fit in one call ({@link AdvDirectionalBatch}), the rest per
     * copy as {@link #AE2}.
     */
    ADV_DIRECTIONAL,
    /** AE2's pattern provider ({@link BulkPort}) ready for the pattern: the whole batch in one call. */
    BULK,
    /** A provider without a limit ({@link RepeatPort}): the batch in one push of its own. */
    REPEAT,
    /** An ExtendedAE assembler matrix ({@link MatrixBatchPort}): the batch in one call, as its push per copy. */
    MATRIX_BATCH,
    /** A pre-cache ExtendedAE assembler matrix: AE2's push per copy, from rows it never keeps. */
    MATRIX,
    /**
     * Any other {@code ICraftingProvider}, and one whose tear card lets it push variants of its pattern's inputs: AE2's own
     * {@code pushPattern}, once per copy.
     */
    AE2;

    /** The fast-lane port of a cached binding: {@link #SPI}, {@link #DIRECT}, or null for the slow lane only. */
    static ProviderPort fast(BindingEntry entry) {
        if (entry.spiAdapter() != null) {
            return SPI;
        }
        return entry.sink() != null ? DIRECT : null;
    }

    /** The slow-lane port of {@code provider} for {@code details} in server tick {@code tick}. */
    static ProviderPort slow(ICraftingProvider provider, IPatternDetails details, long tick) {
        if (TearCards.holds(provider)) {
            return AE2;
        }
        if (provider instanceof AdvDirectionalPort adv && AdvDirectionalBatch.ready(adv, details)) {
            return ADV_DIRECTIONAL;
        }
        if (provider instanceof RepeatPort repeat && repeat.aco$repeats()) {
            return REPEAT;
        }
        return provider instanceof BulkPort port && port.aco$bulkReady(details, tick) ? BULK : crafting(provider, details);
    }

    /** Matrix batching applies only to AE2 crafting patterns. Other providers retain their per-copy path. */
    private static ProviderPort crafting(ICraftingProvider provider, IPatternDetails details) {
        if (details.getClass() != AECraftingPattern.class) {
            return AE2;
        }
        return provider instanceof MatrixBatchPort matrix && matrix.aco$batchReady() ? MATRIX_BATCH : unbatched(provider);
    }

    /** The per-copy port of a crafting pattern into {@code provider}, also where a matrix batch does not apply. */
    static ProviderPort unbatched(ICraftingProvider provider) {
        return MatrixViews.Inputs.reusable(provider) ? MATRIX : AE2;
    }
}
