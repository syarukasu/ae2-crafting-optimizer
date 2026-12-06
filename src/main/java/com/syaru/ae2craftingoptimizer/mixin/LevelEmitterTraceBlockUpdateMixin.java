package com.syaru.ae2craftingoptimizer.mixin;

import appeng.util.BlockUpdate;
import com.syaru.ae2craftingoptimizer.diagnostics.LevelEmitterTrace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BlockUpdate.class, remap = false)
public abstract class LevelEmitterTraceBlockUpdateMixin implements LevelEmitterTrace.QueuedUpdate {
    @Unique private LevelEmitterTrace.Enqueue aco$enqueue;

    @Accessor(value = "pos", remap = false)
    protected abstract BlockPos aco$getUpdatePos();

    @Override
    public void aco$recordEnqueue(LevelAccessor level) {
        aco$enqueue = LevelEmitterTrace.enqueue(level, aco$getUpdatePos());
    }

    @Inject(method = "call", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_46672_(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V",
            remap = false), require = 1, allow = 1)
    private void aco$observeNativeNeighbourUpdate(Level level, CallbackInfo ci) {
        LevelEmitterTrace.deliver(aco$enqueue, level);
    }
}
