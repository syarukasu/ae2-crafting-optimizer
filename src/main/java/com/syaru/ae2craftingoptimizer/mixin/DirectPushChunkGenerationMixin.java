package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.runtime.routing.ProviderSideTable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LevelChunk.class, remap = false)
public abstract class DirectPushChunkGenerationMixin implements ProviderSideTable.ChunkGeneration {
    @Unique private long aco$blockEntityGeneration;

    @Override public long aco$beGeneration() { return aco$blockEntityGeneration; }

    @Inject(method = {"setBlockState", "m_6978_"}, at = @At("HEAD"), require = 1)
    private void aco$beforeBlockStateChange(CallbackInfoReturnable<BlockState> cir) {
        aco$blockEntityGeneration++;
    }

    @Inject(method = {"setBlockEntity", "m_142169_", "removeBlockEntity", "m_8114_",
            "clearAllBlockEntities", "m_187957_"}, at = @At("HEAD"), require = 3)
    private void aco$beforeBlockEntityChange(CallbackInfo ci) {
        aco$blockEntityGeneration++;
    }
}
