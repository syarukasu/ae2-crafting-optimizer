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

    private record Entry(LevelChunk chunk, BlockPos position, BlockEntity entity,
            DirectPushRouter.Sink sink) {}

    private final Entry[] faces = new Entry[Direction.values().length];

    DirectPushRouter.Sink route(ServerLevel level, BlockPos provider, Direction direction, KeyCounter[] inputs) {
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        int side = direction.ordinal();
        // The identity check handles a same-tick replacement without rebinding on
        // unrelated block updates or an active-state toggle in this chunk.
        var entity = chunk.getBlockEntities().get(pos);
        var known = faces[side];
        if (known != null && known.chunk == chunk && known.position.equals(pos) && entity == known.entity
                && known.sink.isLive()) {
            if (!known.sink.matches(inputs)) return null;
            DirectPushRouter.count("directPush.boundFaceReuse");
            return known.sink;
        }
        // This map read cannot create a block entity or load a chunk before delegation.
        DirectPushRouter.Sink sink = null;
        if (entity != null) {
            var receiverSide = direction.getOpposite();
            sink = entity.getClass().getName().equals(GtMachineDirectSink.BLOCK_ENTITY)
                    ? GtMachineDirectSink.bind(entity, receiverSide, inputs)
                    : MekanismDirectSink.bind(entity, receiverSide, inputs);
        }
        faces[side] = sink == null || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != chunk
                || chunk.getBlockEntities().get(pos) != entity ? null : new Entry(chunk, pos, entity, sink);
        if (faces[side] != null) DirectPushRouter.count("directPush.boundFaceCreated");
        return faces[side] == null ? null : sink;
    }

    DirectPushRouter.Sink residual(ServerLevel level, BlockPos provider, Direction direction) {
        var known = faces[direction.ordinal()];
        if (known == null) return null;
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (known.chunk != chunk || !known.position.equals(pos)
                || chunk.getBlockEntities().get(pos) != known.entity || !known.sink.isLive()) return null;
        return known.sink;
    }
}
