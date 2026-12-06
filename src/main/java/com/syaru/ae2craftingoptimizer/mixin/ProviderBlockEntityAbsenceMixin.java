package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = LevelChunk.class, remap = false)
public abstract class ProviderBlockEntityAbsenceMixin {
    @Redirect(method = "m_62934_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;m_155947_()Z"),
            require = 0, allow = 1)
    private boolean aco$observeNonEntityBlock(BlockState state, BlockPos pos) {
        return aco$hasBlockEntity(state, pos);
    }

    @Redirect(method = "createBlockEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;hasBlockEntity()Z"),
            require = 0, allow = 1)
    private boolean aco$observeMappedNonEntityBlock(BlockState state, BlockPos pos) {
        return aco$hasBlockEntity(state, pos);
    }

    @Unique
    private boolean aco$hasBlockEntity(BlockState state, BlockPos pos) {
        boolean hasEntity = state.hasBlockEntity();
        if (!hasEntity) ProviderBlockObservation.observedNonEntityBlock((LevelChunk) (Object) this, pos);
        return hasEntity;
    }
}
