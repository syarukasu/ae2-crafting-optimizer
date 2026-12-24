package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.EjectorIdle;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.config.ConfigInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips a chemical, fluid or energy ejection that would emit nothing ({@link EjectorIdle}): every output tank or
 * container of the type is empty. Every tick still asks, so nothing is ejected later or in another amount; the item
 * ejection ({@code outputItems}, its ten-tick delay and its shuffle) is left as Mekanism has it.
 */
@Pseudo
@Mixin(targets = "mekanism.common.tile.component.TileComponentEjector", remap = false)
public abstract class MekEjectorMixin {
    @Inject(method = "eject", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$idle(TransmissionType type, ConfigInfo info, CallbackInfo ci) {
        if (EjectorIdle.idle(type, info)) {
            ci.cancel();
        }
    }
}
