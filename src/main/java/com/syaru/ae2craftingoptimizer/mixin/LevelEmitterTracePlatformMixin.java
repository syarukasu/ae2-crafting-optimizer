package com.syaru.ae2craftingoptimizer.mixin;

import appeng.hooks.ticking.TickHandler;
import appeng.util.ILevelRunnable;
import appeng.util.Platform;
import com.syaru.ae2craftingoptimizer.diagnostics.LevelEmitterTrace;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = Platform.class, remap = false)
public abstract class LevelEmitterTracePlatformMixin {
    @Redirect(method = "notifyBlocksOfNeighbors", at = @At(value = "INVOKE",
            target = "Lappeng/hooks/ticking/TickHandler;addCallable(Lnet/minecraft/world/level/LevelAccessor;Lappeng/util/ILevelRunnable;)V"),
            require = 1, allow = 1)
    private static void aco$observeEnqueue(TickHandler handler, LevelAccessor level, ILevelRunnable update) {
        handler.addCallable(level, update);
        if (update instanceof LevelEmitterTrace.QueuedUpdate queued) queued.aco$recordEnqueue(level);
    }
}
