package com.syaru.ae2craftingoptimizer.mixin;

import com.lowdragmc.lowdraglib.networking.IPacket;
import com.syaru.ae2craftingoptimizer.compat.machines.LdlibSync;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** LDLib sends nothing to the trackers of a chunk no player tracks: no packet is encoded for nobody. */
@Pseudo
@Mixin(targets = "com.lowdragmc.lowdraglib.networking.forge.Networking", remap = false)
public abstract class LdlibTrackingSendMixin {
    @Inject(method = "sendToTrackingChunk", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$unwatched(IPacket packet, LevelChunk chunk, CallbackInfo ci) {
        if (LdlibSync.unwatched(chunk)) {
            ci.cancel();
        }
    }
}
