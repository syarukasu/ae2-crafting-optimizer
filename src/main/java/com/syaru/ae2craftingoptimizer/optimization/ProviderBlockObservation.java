package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.storage.MEStorage;
import appeng.parts.automation.ForgeExternalStorageStrategy;
import appeng.util.BlockApiCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/** An absent block entity observed inside one native provider target lookup. */
public final class ProviderBlockObservation implements AutoCloseable {
    public interface StrategyCache {
        BlockApiCache<?> aco$blockApiCache();
    }

    public interface InitialTarget {
        void aco$observeAdapterCandidate(boolean empty);
    }

    public interface NativeLookup {}

    private static final ThreadLocal<ProviderBlockObservation> ACTIVE = new ThreadLocal<>();

    private final ProviderBlockObservation previous;
    private Object owner;
    private BlockApiCache<?> expected;
    private boolean external;
    private boolean expectedRead;
    private Object readingLevel;
    private BlockPos readingPos;
    private boolean noEntityType;
    private boolean readInterrupted;
    private Object absentLevel;
    private BlockPos absentPos;
    private Direction absentSide;

    private ProviderBlockObservation() {
        previous = ACTIVE.get();
        if (previous != null) previous.invalidate();
        ACTIVE.set(this);
    }

    public static ProviderBlockObservation open() {
        return new ProviderBlockObservation();
    }

    public static boolean isAvailable() {
        return Support.APPLIED;
    }

    private static final class Support {
        private static final boolean APPLIED = detect();

        private static boolean detect() {
            try {
                return NativeLookup.class.isAssignableFrom(BlockApiCache.class);
            } catch (LinkageError ignored) {
                // Other AE2 distributions can omit or change the native lookup class.
                return false;
            }
        }
    }

    public static <C> C findDirect(Object owner, BlockApiCache<C> cache, Direction side) {
        var attempt = ACTIVE.get();
        if (attempt == null) return cache.find(side);
        if (attempt.expected != null) {
            attempt.invalidate();
            return cache.find(side);
        }
        attempt.clearAbsence();
        attempt.owner = owner;
        attempt.expected = cache;
        attempt.external = false;
        try {
            return cache.find(side);
        } finally {
            attempt.expected = null;
        }
    }

    public static MEStorage createWrapper(Object owner, ExternalStorageStrategy strategy,
            boolean extractableOnly, Runnable invalidationListener) {
        var attempt = ACTIVE.get();
        if (attempt == null) return strategy.createWrapper(extractableOnly, invalidationListener);
        if (attempt.owner != owner || attempt.expected != null
                || strategy.getClass() != ForgeExternalStorageStrategy.class
                || !(strategy instanceof StrategyCache access)) {
            attempt.invalidate();
            try {
                return strategy.createWrapper(extractableOnly, invalidationListener);
            } finally {
                attempt.invalidate();
            }
        }
        attempt.expected = access.aco$blockApiCache();
        attempt.external = true;
        attempt.expectedRead = false;
        try {
            var wrapper = strategy.createWrapper(extractableOnly, invalidationListener);
            if (wrapper != null || !attempt.expectedRead) attempt.invalidate();
            return wrapper;
        } finally {
            attempt.expected = null;
            attempt.external = false;
        }
    }

    public static BlockEntity locate(BlockApiCache<?> cache, ServerLevel level, BlockPos pos, Direction side,
            boolean nativeExternalCapability) {
        var attempt = ACTIVE.get();
        if (attempt == null) return level.getBlockEntity(pos);
        if (attempt.expected != cache || attempt.readingLevel != null
                || (attempt.external && !nativeExternalCapability)) {
            attempt.invalidate();
            return level.getBlockEntity(pos);
        }
        if (attempt.external) attempt.expectedRead = true;
        if (attempt.external && attempt.reusesAbsence(level, pos, side)) {
            return null;
        }
        attempt.beginRead(level, pos);
        try {
            var target = level.getBlockEntity(pos);
            if (target == null && attempt.noEntityType && !attempt.readInterrupted) {
                attempt.publishAbsence(side, level.getServer().isSameThread());
            }
            return target;
        } finally {
            attempt.endRead();
        }
    }

    public static void observedNonEntityBlock(LevelChunk chunk, BlockPos pos) {
        var attempt = ACTIVE.get();
        if (attempt != null) attempt.observeBlockType(chunk.getLevel(), pos);
    }

    boolean reusesAbsence(Object level, BlockPos pos, Direction side) {
        return absentLevel == level && absentSide == side && pos.equals(absentPos);
    }

    void beginRead(Object level, BlockPos pos) {
        clearAbsence();
        readingLevel = level;
        readingPos = pos.immutable();
        readInterrupted = false;
    }

    void observeBlockType(Object level, BlockPos pos) {
        if (readingLevel == level && !readInterrupted && pos.equals(readingPos)) noEntityType = true;
    }

    void publishAbsence(Direction side, boolean ownerThread) {
        if (!ownerThread || !noEntityType || readInterrupted) return;
        absentLevel = readingLevel;
        absentPos = readingPos;
        absentSide = side;
    }

    void endRead() {
        readingLevel = null;
        readingPos = null;
        noEntityType = false;
    }

    private void clearAbsence() {
        absentLevel = null;
        absentPos = null;
        absentSide = null;
        noEntityType = false;
    }

    void invalidate() {
        clearAbsence();
        if (readingLevel != null) readInterrupted = true;
    }

    @Override
    public void close() {
        if (ACTIVE.get() != this) throw new IllegalStateException("Unbalanced provider block observation");
        if (previous == null) ACTIVE.remove();
        else ACTIVE.set(previous);
    }
}
