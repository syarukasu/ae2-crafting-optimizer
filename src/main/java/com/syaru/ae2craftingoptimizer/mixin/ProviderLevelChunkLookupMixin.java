package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = Level.class, remap = false)
public abstract class ProviderLevelChunkLookupMixin implements ProviderBlockObservation.WorldChunkLookup {
    // Keep Level's height/thread checks and the live IMMEDIATE block-entity read.
    @Redirect(method = "m_7702_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_46745_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/chunk/LevelChunk;"),
            require = 0, allow = 1)
    private LevelChunk aco$reuseProviderChunk(Level level, BlockPos pos) {
        return ProviderBlockObservation.lookupChunk(level, pos);
    }

    @Redirect(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getChunkAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/chunk/LevelChunk;"),
            require = 0, allow = 1)
    private LevelChunk aco$reuseMappedProviderChunk(Level level, BlockPos pos) {
        return ProviderBlockObservation.lookupChunk(level, pos);
    }
}
