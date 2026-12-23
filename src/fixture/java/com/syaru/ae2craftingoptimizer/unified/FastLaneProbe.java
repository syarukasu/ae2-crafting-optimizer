package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.runtime.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.runtime.InsertOutcome;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;

/**
 * Fixture access to a job's fast lane: an insert through a direct sink, a contract 3 push, and whether the
 * job gave the lane up.
 */
public final class FastLaneProbe {
    private final FastLane lane;
    private final UnifiedJob job;

    private FastLaneProbe(UnifiedJob job) {
        this.job = job;
        this.lane = new FastLane(new Bindings(Providers.AE2), job);
    }

    /** The fast lane of {@code job}, with no provider bound yet. */
    public static FastLaneProbe of(UnifiedJob job) {
        return new FastLaneProbe(job);
    }

    /** {@code copies} copies of {@code flat} through {@code sink}, as the lane inserts them. */
    public InsertOutcome insert(DirectBatchSink sink, FlatPattern flat, long copies) {
        return lane.insert(sink, flat, copies);
    }

    /** {@code count} executions through the adapter that claims {@code provider}, as the lane pushes them. */
    public boolean spiPush(ICraftingProvider provider, IPatternDetails details, long count) {
        return lane.spiPush(new BindingEntry(provider, details), PatternIds.flat(PatternIds.id(details)), null, count);
    }

    /** What the job's inventory holds of key {@code id}. */
    public long held(int id) {
        return job.cpuInventory().getLongClamped(id);
    }

    public boolean demoted() {
        return lane.anyDemoted();
    }
}
