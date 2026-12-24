package com.syaru.ae2craftingoptimizer.mixin;

import com.lowdragmc.lowdraglib.networking.s2c.SPacketManagedPayload;
import com.lowdragmc.lowdraglib.syncdata.blockentity.IAutoSyncBlockEntity;
import com.syaru.ae2craftingoptimizer.compat.machines.LdlibSync;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** LDLib's sync payload of a block entity whose chunk no player tracks: dirty flags cleared, nothing read. */
@Pseudo
@Mixin(targets = "com.lowdragmc.lowdraglib.networking.s2c.SPacketManagedPayload", remap = false)
public abstract class LdlibPayloadMixin {
    @Inject(method = "of", at = @At("HEAD"), cancellable = true, require = 1)
    private static void aco$unwatched(IAutoSyncBlockEntity entity, boolean force,
            CallbackInfoReturnable<SPacketManagedPayload> result) {
        SPacketManagedPayload unsent = LdlibSync.unsent(entity, force);
        if (unsent != null) {
            result.setReturnValue(unsent);
        }
    }
}
