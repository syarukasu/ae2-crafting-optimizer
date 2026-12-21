package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;

/** Fixture access to which providers {@link StandardSubmit} (and {@code OwnJobs.adopt}) run on the v3 engine. */
public final class SubmitProbe {
    private SubmitProbe() {
    }

    /** {@code SubmitRollback.giveBack}: items a standard craft took before its job could hold them go back. */
    public static void giveBack(UnifiedHost host, appeng.api.stacks.KeyCounter taken, Throwable failure) {
        SubmitRollback.giveBack(host, taken, failure);
    }

    /** Whether {@code provider} serving {@code details} lets a job run on the v3 engine. */
    public static boolean standard(ICraftingProvider provider, IPatternDetails details) {
        return StandardSubmit.standard(provider, details);
    }
}
