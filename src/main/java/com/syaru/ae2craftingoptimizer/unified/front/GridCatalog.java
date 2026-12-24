package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;

/**
 * A grid's {@link PatternCatalog} over the server-wide {@link PatternIds}: any pattern id resolves (a
 * job's patterns keep their ids when its CPU moves); the patterns producing a key are the grid's, in
 * AE2's order.
 */
public final class GridCatalog implements PatternCatalog {
    private final ICraftingService service;

    private GridCatalog(ICraftingService service) {
        this.service = service;
    }

    /** The v3 runtime of the grid of {@code service}. */
    public static GridRuntime<AEKey> runtime(ICraftingService service) {
        return new GridRuntime<>(new GridCatalog(service), KeyIndex.GLOBAL, WaitingBitMask.SHARED);
    }

    @Override
    public FlatPattern patternById(int patternId) {
        return PatternIds.flat(patternId);
    }

    @Override
    public List<FlatPattern> patternsProducing(int keyId) {
        AEKey key = KeyIndex.GLOBAL.keyOf(keyId);
        ObjectArrayList<FlatPattern> found = new ObjectArrayList<>();
        if (key != null) {
            for (IPatternDetails details : service.getCraftingFor(key)) {
                found.add(PatternIds.flat(PatternIds.id(details)));
            }
        }
        return found;
    }
}
