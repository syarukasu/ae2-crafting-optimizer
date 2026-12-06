package com.syaru.ae2craftingoptimizer.optimization;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** Scratch frames for synchronous provider lookups. Idle frames hold no world or provider state. */
final class ProviderLookupFrames {
    private static final ThreadLocal<ProviderLookupFrames> LOCAL =
            ThreadLocal.withInitial(ProviderLookupFrames::new);

    final Thread owner = Thread.currentThread();
    PatternTargetQueryScope query;
    PatternTargetQueryScope idleQuery;
    ProviderBlockObservation block;
    ProviderBlockObservation idleBlock;
    ProviderBlockObservation.ClosedReceiver initialReceiver;
    ProviderBlockObservation.EmptyEndpoint initialEmpty;
    Level firstBlockLevel;
    BlockPos firstBlockPos;
    boolean firstBlockNonEntity;
    boolean firstBlockInterrupted;
    Level initialLevel;
    BlockPos initialPosition;

    static ProviderLookupFrames current() {
        return LOCAL.get();
    }
}
