package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import com.syaru.ae2craftingoptimizer.compat.AdvDirectionalBatch;
import com.syaru.ae2craftingoptimizer.compat.AdvDirectionalPort;
import com.syaru.ae2craftingoptimizer.compat.MatrixInputs;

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
     * An AdvancedAE provider ({@link AdvDirectionalPort}) ready for a directional processing pattern: the whole
     * copies that surely fit in one call ({@link AdvDirectionalBatch}), the rest per copy as {@link #AE2}.
     */
    ADV_DIRECTIONAL,
    /** AE2's pattern provider ({@link BulkPort}) ready for the pattern: the whole batch in one call. */
    BULK,
    /** A pre-cache ExtendedAE assembler matrix: AE2's push per copy, from rows it never keeps. */
    MATRIX,
    /** Any other {@code ICraftingProvider}: AE2's own {@code pushPattern}, once per copy. */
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
        if (provider instanceof AdvDirectionalPort adv && AdvDirectionalBatch.ready(adv, details)) {
            return ADV_DIRECTIONAL;
        }
        return provider instanceof BulkPort port && port.aco$bulkReady(details, tick) ? BULK : perCopy(provider, details);
    }

    /** AE2's own push per copy: from reused rows for a pre-cache matrix, from fresh ones otherwise. */
    private static ProviderPort perCopy(ICraftingProvider provider, IPatternDetails details) {
        return details.getClass() == AECraftingPattern.class && MatrixInputs.reusable(provider) ? MATRIX : AE2;
    }
}
