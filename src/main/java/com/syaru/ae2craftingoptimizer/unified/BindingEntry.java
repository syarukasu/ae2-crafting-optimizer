package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.runtime.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.runtime.DispatchLane;
import com.syaru.ae2craftingoptimizer.runtime.Lanes;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchTargetSpi;

/**
 * One provider of a pattern as a job cached it. A provider an add-on claims through contract 3
 * ({@link AcoBatchTargetSpi}: AE2 Machines factories, AAC buses, InsaneAE bulk providers) is resolved
 * once here, with its provider-owned target, and takes whole batches through that adapter. Any other
 * provider keeps its direct sink if its lane was fast (with the target chunk's generation then), and
 * whether only its configuration (blocking mode, crafting lock) kept it on the slow lane.
 */
final class BindingEntry {
    private final ICraftingProvider provider;
    private final AcoBatchTargetSpi spiAdapter;
    private final Object spiTarget;
    private final DirectBatchSink sink;
    private final int targetGen;
    private final boolean configLimited;

    BindingEntry(ICraftingProvider provider, IPatternDetails details) {
        this.provider = provider;
        this.spiAdapter = AcoV5.registry().findBatchTarget(provider, details, null).orElse(null);
        this.spiTarget = ownedTarget(spiAdapter, provider);
        DispatchLane lane = spiAdapter == null ? Lanes.classifyStructure(provider, details) : null;
        this.sink = lane instanceof DispatchLane.FastBatch fast ? fast.sink() : null;
        this.targetGen = sink == null ? 0 : Lanes.targetGen(provider, sink);
        this.configLimited = lane != null && sink == null && hasConfigSwitch(provider);
    }

    private static boolean hasConfigSwitch(ICraftingProvider provider) {
        return provider instanceof PatternProviderLogic logic && Lanes.standard(logic) && !Lanes.configPlain(logic);
    }

    private static Object ownedTarget(AcoBatchTargetSpi adapter, ICraftingProvider provider) {
        return adapter == null ? null : adapter.resolveProviderOwnedTarget(provider).orElse(null);
    }

    ICraftingProvider provider() {
        return provider;
    }

    /** The contract 3 adapter that claimed this provider, or null. */
    AcoBatchTargetSpi spiAdapter() {
        return spiAdapter;
    }

    /** The adapter's provider-owned target, or null when the adapter names none. */
    Object spiTarget() {
        return spiTarget;
    }

    /** The direct sink, or null on the slow lane or for an adapter's provider. */
    DirectBatchSink sink() {
        return sink;
    }

    /** Whether the executor may hand this provider whole batches: an adapter's or a direct sink's. */
    boolean isFastEligible() {
        return spiAdapter != null || sink != null;
    }

    /**
     * Whether the cached fast lane still holds: an adapter answers for its own target at every batch;
     * a direct sink needs the same configuration and the target chunk unchanged.
     */
    boolean fastStillValid() {
        return spiAdapter != null
                || Lanes.configPlain(provider) && Lanes.targetGen(provider, sink) == targetGen;
    }

    /** Whether a slow entry held back by its configuration alone could now take the fast lane. */
    boolean couldUpgrade() {
        return configLimited && Lanes.configPlain(provider);
    }
}
