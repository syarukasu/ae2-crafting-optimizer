package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.compat.machines.TileContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the initial container changes. All of ApoEx's tick, recursion, exception and cleanup paths remain intact. */
@Pseudo
@Mixin(targets = "com.youtyan.apoex.util.ApoExContext", remap = false)
public abstract class ApoExTileContextMixin {
    @Mutable
    @Final
    @Shadow
    private static ThreadLocal<?> MEKANISM_TILE;

    @Inject(method = "<clinit>", at = @At("RETURN"), require = 0)
    private static void aco$reuseTileSlot(CallbackInfo ci) {
        if (MEKANISM_TILE.getClass() == ThreadLocal.class) {
            MEKANISM_TILE = TileContext.create();
        }
    }
}
