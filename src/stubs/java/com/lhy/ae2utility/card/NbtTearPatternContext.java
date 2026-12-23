package com.lhy.ae2utility.card;

import appeng.api.crafting.IPatternDetails;

/** The pattern whose inputs this thread is asked about. Compile-only signature of AE2 Utility 1.20.1.3. Never bundled. */
public final class NbtTearPatternContext {
    private NbtTearPatternContext() {
    }

    public static NbtTearScope enter(IPatternDetails details) {
        throw new AssertionError();
    }
}
