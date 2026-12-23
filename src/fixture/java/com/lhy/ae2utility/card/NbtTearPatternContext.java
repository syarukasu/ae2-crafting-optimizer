package com.lhy.ae2utility.card;

import appeng.api.crafting.IPatternDetails;

/** The pattern whose inputs this thread is asked about. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public final class NbtTearPatternContext {
    private static final ThreadLocal<IPatternDetails> CONTEXT = new ThreadLocal<>();

    private NbtTearPatternContext() {
    }

    public static NbtTearScope enter(IPatternDetails value) {
        return NbtTearScope.enter(CONTEXT, value);
    }

    public static IPatternDetails get() {
        return CONTEXT.get();
    }
}
