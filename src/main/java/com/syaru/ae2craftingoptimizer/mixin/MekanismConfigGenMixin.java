package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.compat.TargetUpdates;
import com.syaru.ae2craftingoptimizer.runtime.TargetStamp;
import mekanism.common.tile.base.TileEntityMekanism;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Push-target stamps ({@code TargetStamp}): a Mekanism side-config change re-exposes the machine's slots, so
 * verdicts expire.
 */
@Pseudo
@Mixin(targets = "mekanism.common.tile.component.TileComponentConfig", remap = false)
public abstract class MekanismConfigGenMixin implements TargetUpdates {
    @Shadow
    @Final
    public TileEntityMekanism tile;

    @Inject(method = {"sideChanged", "read"}, at = @At("HEAD"), require = 2)
    private void aco$configChanging(CallbackInfo ci) {
        TargetStamp.bump(tile.getLevel(), tile.getBlockPos());
    }
}
