package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;

/**
 * Creates the v3 {@link GridRuntime} of a grid over the server-wide key index and waiting mask that
 * AE2's own CPUs use too, so one bit test in {@code insertIntoCpus} serves both and a v3 job's tables
 * stay valid when its CPU moves between grids.
 */
public final class UnifiedRuntimes {
    private UnifiedRuntimes() {
    }

    public static GridRuntime<AEKey> create(PatternCatalog catalog) {
        return new GridRuntime<>(catalog, KeyIndex.GLOBAL, WaitingBitMask.SHARED);
    }
}
