package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.api.ChunkGenHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Chunk generations: a counter per loaded chunk, bumped on block state and block entity changes and
 * on Mekanism side-config and GTCEu facing/cover changes. A cached push-target verdict stays valid
 * while the generation of the target's chunk is unchanged.
 */
public final class AcoChunkGen {
    /** Generation reported for an unloaded chunk; never equal to a cached value. */
    public static final int UNLOADED = Integer.MIN_VALUE;
    private static int counter;

    private AcoChunkGen() {
    }

    /**
     * A fresh generation value, unique server-wide until the counter wraps, so that a reloaded chunk
     * never repeats a generation that a verdict cached for its previous instance.
     */
    public static int next() {
        counter = counter == Integer.MAX_VALUE ? 0 : counter + 1;
        return counter;
    }

    /** The generation of the loaded chunk holding {@code pos}, or {@link #UNLOADED}. */
    public static int gen(Level level, long pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(
                BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
        return chunk instanceof ChunkGenHolder holder ? holder.aco$gen() : UNLOADED;
    }

    /** Bumps the chunk of {@code pos} if it is loaded. */
    public static void bump(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk instanceof ChunkGenHolder holder) {
            holder.aco$bump();
        }
    }

    /** Bumps the chunk of a block entity whose exposed sides just changed. */
    public static void bump(BlockEntity blockEntity) {
        if (blockEntity != null) {
            bump(blockEntity.getLevel(), blockEntity.getBlockPos());
        }
    }
}
