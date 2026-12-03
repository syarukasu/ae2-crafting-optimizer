package com.syaru.ae2craftingoptimizer.optimization;

/** Scratch frames for synchronous provider lookups. Idle frames hold no world or provider state. */
final class ProviderLookupFrames {
    private static final ThreadLocal<ProviderLookupFrames> LOCAL =
            ThreadLocal.withInitial(ProviderLookupFrames::new);

    final Thread owner = Thread.currentThread();
    PatternTargetQueryScope query;
    PatternTargetQueryScope idleQuery;
    ProviderBlockObservation block;
    ProviderBlockObservation idleBlock;

    static ProviderLookupFrames current() {
        return LOCAL.get();
    }
}
