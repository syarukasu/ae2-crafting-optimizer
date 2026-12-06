package com.syaru.ae2craftingoptimizer.diagnostics;

import appeng.api.stacks.AEKey;
import appeng.parts.automation.StorageLevelEmitterPart;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import jdk.jfr.Enabled;
import jdk.jfr.Event;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;

/** Opt-in recording of the two native stages of storage level emitter notifications. */
public final class LevelEmitterTrace {
    public static final boolean ENABLED = Boolean.getBoolean("aco.measure.levelEmitterTrace");
    private static final ThreadLocal<Frame> CURRENT = new ThreadLocal<>();
    private static final AtomicInteger OUTSIDE_TICK = new AtomicInteger();

    private LevelEmitterTrace() {
    }

    public interface EmitterOwner {
        StorageLevelEmitterPart aco$emitter();
    }

    public interface QueuedUpdate {
        void aco$recordEnqueue(LevelAccessor level);
    }

    @Name("aco.LevelEmitterTick")
    @Enabled(true)
    @StackTrace(false)
    public static final class Tick extends Event {
        public int tick;
        public int notifications;
        public int emitterCallbacks;
        public int sparsePasses;
        public int sparseKeys;
        public int retainedPasses;
        public int sparseEmitterCallbacks;
        public int untracked;
    }

    @Name("aco.LevelEmitterNeighbour")
    @Enabled(true)
    @StackTrace(false)
    public static final class Neighbour extends Event {
        public int tick;
        public int ordinal;
        public int phase;
        public int enqueueTick;
        public int enqueueOrdinal;
        public String dimension;
        public long origin;
        public long target;
        public String key;
        public long amount;
        public int callbackOrdinal;
    }

    private static final class Frame {
        final Tick event = new Tick();
        Callback callback;
    }

    public record Callback(String dimension, long origin, String key, long amount, int ordinal) {
    }

    public record Enqueue(Callback callback, int tick, int ordinal, long target) {
    }

    public static void beginTick(int tick) {
        var frame = new Frame();
        frame.event.tick = tick;
        if (CURRENT.get() != null) frame.event.untracked++;
        CURRENT.set(frame);
    }

    public static void endTick() {
        var frame = CURRENT.get();
        if (frame == null) {
            OUTSIDE_TICK.incrementAndGet();
            return;
        }
        CURRENT.remove();
        if (frame.callback != null) frame.event.untracked++;
        frame.event.untracked += OUTSIDE_TICK.getAndSet(0);
        frame.event.commit();
    }

    public static Callback enterCallback(Object receiver, AEKey key, long amount, boolean sparse) {
        boolean emitter = receiver instanceof EmitterOwner;
        var frame = CURRENT.get();
        if (frame == null) {
            if (emitter) OUTSIDE_TICK.incrementAndGet();
            return null;
        }
        var previous = frame.callback;
        frame.callback = null;
        if (emitter) {
            int ordinal = ++frame.event.emitterCallbacks;
            if (sparse) frame.event.sparseEmitterCallbacks++;
            try {
                var blockEntity = ((EmitterOwner) receiver).aco$emitter().getBlockEntity();
                var level = blockEntity.getLevel();
                if (level == null || level.isClientSide()) {
                    frame.event.untracked++;
                } else {
                    frame.callback = new Callback(level.dimension().location().toString(),
                            blockEntity.getBlockPos().asLong(), canonical(key.toTagGeneric()), amount, ordinal);
                }
            } catch (RuntimeException | LinkageError failure) {
                frame.event.untracked++;
            }
        }
        return previous;
    }

    public static void exitCallback(Callback previous) {
        var frame = CURRENT.get();
        if (frame != null) frame.callback = previous;
    }

    public static Enqueue enqueue(LevelAccessor level, BlockPos pos) {
        var frame = CURRENT.get();
        if (frame == null || frame.callback == null) return null;
        try {
            if (!matches(frame.callback, level)) {
                frame.event.untracked++;
                return null;
            }
            var enqueue = new Enqueue(frame.callback, frame.event.tick, ++frame.event.notifications, pos.asLong());
            emit(frame.event.tick, enqueue.ordinal(), 0, enqueue);
            return enqueue;
        } catch (RuntimeException | LinkageError failure) {
            frame.event.untracked++;
            return null;
        }
    }

    public static void deliver(Enqueue enqueue, Level level) {
        if (enqueue == null) return;
        var frame = CURRENT.get();
        if (frame == null) {
            OUTSIDE_TICK.incrementAndGet();
            return;
        }
        try {
            if (matches(enqueue.callback(), level)) {
                emit(frame.event.tick, ++frame.event.notifications, 1, enqueue);
            } else {
                frame.event.untracked++;
            }
        } catch (RuntimeException | LinkageError failure) {
            frame.event.untracked++;
        }
    }

    public static void sparsePass() {
        var frame = CURRENT.get();
        if (frame != null) frame.event.sparsePasses++;
    }

    public static void sparseKey() {
        var frame = CURRENT.get();
        if (frame != null) frame.event.sparseKeys++;
    }

    public static void retainedPass() {
        var frame = CURRENT.get();
        if (frame != null) frame.event.retainedPasses++;
    }

    private static boolean matches(Callback callback, LevelAccessor level) {
        return level instanceof Level actual && callback.dimension().equals(actual.dimension().location().toString());
    }

    private static void emit(int tick, int ordinal, int phase, Enqueue enqueue) {
        var callback = enqueue.callback();
        var event = new Neighbour();
        event.tick = tick;
        event.ordinal = ordinal;
        event.phase = phase;
        event.enqueueTick = enqueue.tick();
        event.enqueueOrdinal = enqueue.ordinal();
        event.dimension = callback.dimension();
        event.origin = callback.origin();
        event.target = enqueue.target();
        event.key = callback.key();
        event.amount = callback.amount();
        event.callbackOrdinal = callback.ordinal();
        event.commit();
    }

    private static String canonical(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            var result = new StringBuilder("{");
            for (String name : new TreeSet<>(compound.getAllKeys())) {
                append(result, name);
                append(result, canonical(compound.get(name)));
            }
            return result.append('}').toString();
        }
        if (tag instanceof ListTag list) {
            var result = new StringBuilder("[");
            for (Tag child : list) append(result, canonical(child));
            return result.append(']').toString();
        }
        return tag.getId() + ":" + tag;
    }

    private static void append(StringBuilder result, String value) {
        result.append(value.length()).append(':').append(value);
    }
}
