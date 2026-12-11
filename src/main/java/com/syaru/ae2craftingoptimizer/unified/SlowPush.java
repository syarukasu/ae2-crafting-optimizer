package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.ProviderBulk;

/**
 * Hands a slow-lane batch to one provider. A provider that is a {@link BulkPort} ready for the pattern
 * takes the whole batch in one call ({@link ProviderBulk}); any other provider, and a port whose
 * configuration a bulk push cannot stand for (blocking mode, a crafting lock, a crafting machine beside
 * it, another mod's provider), gets AE2's own {@code pushPattern} once per copy, each with fresh
 * per-slot inputs (a provider may keep them), until it refuses. The copies taken stay known when a
 * provider throws ({@link #taken}), so that they are booked all the same.
 */
final class SlowPush {
    private final ProviderBulk bulk;
    private final Resolution resolution;
    private long taken;
    private boolean viaBulk;

    SlowPush(Resolution resolution) {
        this.resolution = resolution;
        this.bulk = new ProviderBulk(resolution.merged());
    }

    /** No push yet: {@link #taken} is 0. */
    void clear() {
        taken = 0L;
        viaBulk = false;
    }

    /** The copies the last {@link #push} handed to its provider, also when the provider threw. */
    long taken() {
        return viaBulk ? bulk.pushed() : taken;
    }

    /** Pushes up to {@code copies} copies of the step's choice; returns the copies the provider took. */
    long push(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        clear();
        if (provider instanceof BulkPort port && port.aco$bulkReady(details, tick)) {
            Diag.count(Diag.Counter.BULK_PUSHES);
            viaBulk = true;
            return bulk.push(port, copies, tick);
        }
        int slots = details.getInputs().length;
        boolean took = true;
        while (taken < copies && took) {
            Diag.count(Diag.Counter.PATTERN_PUSHES);
            took = provider.pushPattern(details, resolution.counters(slots));
            taken += took ? 1L : 0L;
        }
        return taken;
    }
}
