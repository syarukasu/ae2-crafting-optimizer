package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.ChunkGenHolder;
import com.syaru.ae2craftingoptimizer.runtime.AcoChunkGen;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M4 AcoChunkGen. Named by both the official (development) and SRG (production) method names, as
 * the refmap-free {@code remap = false} configuration of this mod requires; exactly one set exists.
 */
@Mixin(value = LevelChunk.class, remap = false)
public abstract class LevelChunkGenMixin implements ChunkGenHolder {
    @Unique
    private int aco$gen = AcoChunkGen.next();

    @Override
    public int aco$gen() {
        return aco$gen;
    }

    @Override
    public void aco$bump() {
        aco$gen = AcoChunkGen.next();
    }

    @Inject(method = {"setBlockState", "m_6978_"}, at = @At("HEAD"), require = 1)
    private void aco$blockChanging(CallbackInfoReturnable<BlockState> cir) {
        aco$bump();
    }

    @Inject(method = {"setBlockEntity", "m_142169_", "removeBlockEntity", "m_8114_"}, at = @At("HEAD"),
            require = 2)
    private void aco$blockEntityChanging(CallbackInfo ci) {
        aco$bump();
    }
}
