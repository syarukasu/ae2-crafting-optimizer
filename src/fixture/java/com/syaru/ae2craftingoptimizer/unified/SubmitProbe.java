package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;

/** Fixture access to which providers {@link StandardSubmit} (and {@code OwnJobs.adopt}) run on the v3 engine. */
public final class SubmitProbe {
    private SubmitProbe() {
    }

    /** Whether {@code provider} serving {@code details} lets a job run on the v3 engine. */
    public static boolean standard(ICraftingProvider provider, IPatternDetails details) {
        return StandardSubmit.standard(provider, details);
    }
}
