package com.syaru.ae2craftingoptimizer.runtime.target;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * What a cached push-target verdict was taken for: the target block's state and block entity, by identity
 * (a rotation, a replaced, removed or unloaded block changes one of them), and the server-wide epoch of the
 * side changes that keep both (Mekanism side configuration, GTCEu facing and covers, see {@link #bump}).
 * Checking it reads the target's own chunk only; no block change anywhere else is hooked. Server thread.
 */
public final class TargetStamp {
    private static int epoch;
    private final BlockPos pos;
    private final BlockState state;
    private final BlockEntity entity;
    private final int seen;
    private final LevelChunk chunk;

    private TargetStamp(LevelChunk chunk, BlockPos pos, BlockState state, BlockEntity entity, int seen) {
        this.chunk = chunk;
        this.pos = pos;
        this.state = state;
        this.entity = entity;
        this.seen = seen;
    }

    /**
     * The sides of a machine in {@code level} changed without a block change (side configuration, facing,
     * cover): every stamp expires. A machine being loaded (no level yet) or a client copy changes none.
     */
    public static void bump(Level level) {
        if (level != null && !level.isClientSide()) {
            epoch++;
        }
    }

    /** The target at {@code pos} as it is now, or null while its chunk is not loaded. */
    public static TargetStamp take(Level level, BlockPos pos) {
        LevelChunk chunk = chunk(level, pos);
        return chunk == null ? null : new TargetStamp(chunk, pos, chunk.getBlockState(pos), chunk.getBlockEntity(pos), epoch);
    }

    /** Whether the target is loaded and unchanged since it was taken; allocates nothing. */
    public boolean unchanged(Level level) {
        if (entity != null) {
            return seen == epoch && stands(level);
        }
        LevelChunk chunk = seen == epoch ? chunk(level, pos) : null;
        return chunk != null && chunk.getBlockState(pos) == state && chunk.getBlockEntity(pos) == entity;
    }

    /** A block entity told of its removal, its unloading and its new state is at its place for as long as it was told of none. */
    private boolean stands(Level level) {
        return !entity.isRemoved() && entity.getBlockState() == state && entity.getLevel() == level
                && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    public BlockPos pos() {
        return pos;
    }

    private static LevelChunk chunk(Level level, BlockPos pos) {
        return level == null ? null : level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }
}
