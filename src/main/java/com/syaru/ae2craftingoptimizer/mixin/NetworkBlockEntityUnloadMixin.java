package com.syaru.ae2craftingoptimizer.mixin;

import appeng.blockentity.grid.AENetworkBlockEntity;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AE2's chunk unload path of a networked block ({@code onChunkUnloaded}: the chunk was saved, now the
 * block's grid node is destroyed). A crafting CPU block hands it to its v3 job first, which leaves the
 * grid, the waiting mask and the ticker without returning anything (the saved chunk holds it).
 */
@Mixin(value = AENetworkBlockEntity.class, remap = false)
public abstract class NetworkBlockEntityUnloadMixin {
    @Inject(method = "onChunkUnloaded", at = @At("HEAD"), require = 1)
    private void aco$unloadCpuJob(CallbackInfo ci) {
        if ((Object) this instanceof UnifiedHost.Block block) {
            block.aco$chunkUnloaded();
        }
    }
}
