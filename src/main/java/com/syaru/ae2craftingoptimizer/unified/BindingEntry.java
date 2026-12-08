package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.runtime.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.runtime.DispatchLane;
import com.syaru.ae2craftingoptimizer.runtime.Lanes;

/**
 * One provider of a pattern as a job cached it: its direct sink if its lane was fast (with the target
 * chunk's generation then), and whether only its configuration (blocking mode, crafting lock) kept it
 * on the slow lane.
 */
final class BindingEntry {
    private final ICraftingProvider provider;
    private final DirectBatchSink sink;
    private final int targetGen;
    private final boolean configLimited;

    BindingEntry(ICraftingProvider provider, IPatternDetails details) {
        DispatchLane lane = Lanes.classifyStructure(provider, details);
        this.provider = provider;
        this.sink = lane instanceof DispatchLane.FastBatch fast ? fast.sink() : null;
        this.targetGen = sink == null ? 0 : Lanes.targetGen(provider, sink);
        this.configLimited = sink == null && !Lanes.configPlain(provider);
    }

    ICraftingProvider provider() {
        return provider;
    }

    /** The direct sink, or null on the slow lane. */
    DirectBatchSink sink() {
        return sink;
    }

    /** Whether the cached fast lane still holds: same configuration and the target chunk unchanged. */
    boolean fastStillValid() {
        return Lanes.configPlain(provider) && Lanes.targetGen(provider, sink) == targetGen;
    }

    /** Whether a slow entry held back by its configuration alone could now take the fast lane. */
    boolean couldUpgrade() {
        return configLimited && Lanes.configPlain(provider);
    }
}
