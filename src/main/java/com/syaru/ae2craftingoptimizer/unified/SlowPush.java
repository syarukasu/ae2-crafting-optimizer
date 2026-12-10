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
 * per-slot inputs (a provider may keep them), until it refuses.
 */
final class SlowPush {
    private final ProviderBulk bulk;
    private final Resolution resolution;

    SlowPush(Resolution resolution) {
        this.resolution = resolution;
        this.bulk = new ProviderBulk(resolution.merged());
    }

    /** Pushes up to {@code copies} copies of the step's choice; returns the copies the provider took. */
    long push(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        if (provider instanceof BulkPort port && port.aco$bulkReady(details, tick)) {
            Diag.count(Diag.Counter.BULK_PUSHES);
            return bulk.push(port, copies, tick);
        }
        int slots = details.getInputs().length;
        long pushed = 0L;
        boolean taken = true;
        while (pushed < copies && taken) {
            Diag.count(Diag.Counter.PATTERN_PUSHES);
            taken = provider.pushPattern(details, resolution.counters(slots));
            pushed += taken ? 1L : 0L;
        }
        return pushed;
    }
}
