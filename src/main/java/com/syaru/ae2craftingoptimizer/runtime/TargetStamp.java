package com.syaru.ae2craftingoptimizer.runtime;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * What a cached push-target verdict was taken for: the target block's state and block entity, by identity
 * (a rotation, a replaced, removed or unloaded block changes one of them), and the generation of that one
 * position's side changes that keep both (Mekanism side configuration, GTCEu facing and covers, see
 * {@link #bump}). A machine changing elsewhere, in this level or another, expires no stamp of this target.
 * Checking a stamp reads the target's own chunk only and allocates nothing. Server thread.
 */
public final class TargetStamp {
    /** Per level, the side-change generation of each position that ever changed (absent: 0). */
    private static final Map<Level, Long2IntOpenHashMap> GENERATIONS = new WeakHashMap<>();
    private final BlockPos pos;
    private final BlockState state;
    private final BlockEntity entity;
    private final int seen;

    private TargetStamp(BlockPos pos, BlockState state, BlockEntity entity, int seen) {
        this.pos = pos;
        this.state = state;
        this.entity = entity;
        this.seen = seen;
    }

    /**
     * The sides of the machine at {@code pos} in {@code level} changed without a block change (side
     * configuration, facing, cover): the stamps of that position expire, no other. A machine being loaded
     * (no level yet) or a client copy changes none.
     */
    public static void bump(Level level, BlockPos pos) {
        if (level != null && pos != null && !level.isClientSide()) {
            GENERATIONS.computeIfAbsent(level, created -> new Long2IntOpenHashMap()).addTo(pos.asLong(), 1);
        }
    }

    /** Forgets every generation (the server stopped). */
    public static void clear() {
        GENERATIONS.clear();
    }

    /** The target at {@code pos} as it is now, or null while its chunk is not loaded. Registers nothing. */
    public static TargetStamp take(Level level, BlockPos pos) {
        LevelChunk chunk = chunk(level, pos);
        return chunk == null ? null
                : new TargetStamp(pos, chunk.getBlockState(pos), chunk.getBlockEntity(pos), generation(level, pos));
    }

    /** Whether the target is loaded and unchanged since it was taken; allocates nothing. */
    public boolean unchanged(Level level) {
        LevelChunk chunk = current(level) ? chunk(level, pos) : null;
        return chunk != null && chunk.getBlockState(pos) == state && chunk.getBlockEntity(pos) == entity;
    }

    /** Whether no side change of this stamp's position in {@code level} happened since it was taken. */
    boolean current(Level level) {
        return seen == generation(level, pos);
    }

    /** A stamp of {@code pos} in {@code level} without its block (fixtures: generations only). */
    static TargetStamp detached(Level level, BlockPos pos) {
        return new TargetStamp(pos, null, null, generation(level, pos));
    }

    /** How many positions of {@code level} ever changed sides (fixtures: nothing is registered by a read). */
    static int positions(Level level) {
        Long2IntOpenHashMap generations = GENERATIONS.get(level);
        return generations == null ? 0 : generations.size();
    }

    public BlockPos pos() {
        return pos;
    }

    /** The side-change generation of {@code pos} in {@code level}: 0 until it first changes. */
    private static int generation(Level level, BlockPos pos) {
        Long2IntOpenHashMap generations = level == null || GENERATIONS.isEmpty() ? null : GENERATIONS.get(level);
        return generations == null ? 0 : generations.get(pos.asLong());
    }

    private static LevelChunk chunk(Level level, BlockPos pos) {
        return level == null ? null : level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }
}
