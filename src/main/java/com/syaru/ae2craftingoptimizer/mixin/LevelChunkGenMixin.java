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

/** Counts block and block-entity changes under NeoForge's official runtime names. */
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

    @Inject(method = "setBlockState", at = @At("HEAD"), require = 1)
    private void aco$blockChanging(CallbackInfoReturnable<BlockState> cir) {
        aco$bump();
    }

    @Inject(method = {"setBlockEntity", "removeBlockEntity"}, at = @At("HEAD"),
            require = 2)
    private void aco$blockEntityChanging(CallbackInfo ci) {
        aco$bump();
    }
}
