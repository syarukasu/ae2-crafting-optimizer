package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import com.syaru.ae2craftingoptimizer.optimization.RadiumProviderChunks;
import java.lang.invoke.MethodHandles;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = ServerChunkCache.class, remap = false)
public abstract class ProviderFullChunkCacheMixin implements ProviderBlockObservation.FullChunkCache {
    @Shadow(aliases = "f_8330_") @Final private Thread mainThread;
    @Shadow(aliases = "f_8337_") @Final private long[] lastChunkPos;
    @Shadow(aliases = "f_8338_") @Final private ChunkStatus[] lastChunkStatus;
    @Shadow(aliases = "f_8339_") @Final private ChunkAccess[] lastChunk;
    @Unique private RadiumProviderChunks aco$radiumChunks;

    @Override
    public LevelChunk aco$confirmedProviderChunk(ServerLevel level, BlockPos pos, LevelChunk observed) {
        if (Thread.currentThread() != mainThread || observed.getLevel() != level) return null;
        if (RadiumProviderChunks.usesAlternativeCache()) {
            if (aco$radiumChunks == null) {
                aco$radiumChunks = RadiumProviderChunks.read((ServerChunkCache) (Object) this, MethodHandles.lookup());
            }
            return aco$radiumChunks.confirms(pos, observed) ? observed : null;
        }
        // Inspect the same first cached FULL entry that vanilla would return today.
        if (lastChunk[0] != observed || level.getProfiler() != InactiveProfiler.INSTANCE
                || !ProviderBlockObservation.matchesCurrentFullChunk(observed, lastChunk[0],
                        lastChunkStatus[0] == ChunkStatus.FULL, ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4),
                        lastChunkPos[0])) {
            return null;
        }
        return observed;
    }
}
