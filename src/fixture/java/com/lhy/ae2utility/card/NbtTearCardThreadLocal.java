package com.lhy.ae2utility.card;

/** The card of the provider at work on this thread. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public final class NbtTearCardThreadLocal {
    private static final ThreadLocal<NbtTearFilter> CONTEXT = new ThreadLocal<>();

    private NbtTearCardThreadLocal() {
    }

    public static NbtTearScope enter(NbtTearFilter value) {
        return NbtTearScope.enter(CONTEXT, value);
    }

    public static NbtTearFilter get() {
        return CONTEXT.get();
    }
}
