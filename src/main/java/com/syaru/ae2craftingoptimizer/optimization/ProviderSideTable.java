package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismDirectSink;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/** One owned route per provider face. An unavailable route is retried through the native provider. */
public final class ProviderSideTable {
    public interface ChunkGeneration {
        long aco$beGeneration();
    }

    private record Entry(LevelChunk chunk, BlockPos position, long generation, BlockEntity entity,
            DirectPushRouter.Sink sink) {}

    private final Entry[] faces = new Entry[Direction.values().length];

    DirectPushRouter.Sink route(ServerLevel level, BlockPos provider, Direction direction, KeyCounter[] inputs) {
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (!(chunk instanceof ChunkGeneration generation)) return null;
        int side = direction.ordinal();
        long version = generation.aco$beGeneration();
        var known = faces[side];
        if (known != null && known.chunk == chunk && known.position.equals(pos)
                && known.generation == version && chunk.getBlockEntities().get(pos) == known.entity
                && known.sink.isLive()) {
            if (known.sink.matches(inputs)) return known.sink;
        }
        // This map read cannot create a block entity or load a chunk before delegation.
        var entity = chunk.getBlockEntities().get(pos);
        var sink = entity == null ? null : MekanismDirectSink.bind(entity, direction.getOpposite(), inputs);
        faces[side] = sink == null || generation.aco$beGeneration() != version
                ? null : new Entry(chunk, pos, version, entity, sink);
        return faces[side] == null ? null : sink;
    }

    DirectPushRouter.Sink residual(ServerLevel level, BlockPos provider, Direction direction) {
        var known = faces[direction.ordinal()];
        if (known == null) return null;
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (known.chunk != chunk || !known.position.equals(pos) || !(chunk instanceof ChunkGeneration generation)
                || known.generation != generation.aco$beGeneration()
                || chunk.getBlockEntities().get(pos) != known.entity || !known.sink.isLive()) return null;
        return known.sink;
    }
}
