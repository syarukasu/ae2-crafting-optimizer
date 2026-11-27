package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import com.syaru.ae2craftingoptimizer.optimization.ProviderChunkCacheAccess;
import java.lang.invoke.MethodHandles;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = ServerChunkCache.class, remap = false)
public abstract class ProviderFullChunkCacheMixin implements ProviderBlockObservation.FullChunkCache {
    @Unique private ProviderChunkCacheAccess aco$providerChunks;

    @Override
    public LevelChunk aco$confirmedProviderChunk(ServerLevel level, BlockPos pos, LevelChunk observed) {
        return aco$providerCache().confirms(level, pos, observed) ? observed : null;
    }

    @Override
    public LevelChunk aco$firstFullProviderChunk(ServerLevel level, BlockPos pos) {
        return aco$providerCache().firstFullChunk(level, pos);
    }

    @Unique
    private ProviderChunkCacheAccess aco$providerCache() {
        if (aco$providerChunks == null) {
            aco$providerChunks = ProviderChunkCacheAccess.read((ServerChunkCache) (Object) this, MethodHandles.lookup());
        }
        return aco$providerChunks;
    }
}
