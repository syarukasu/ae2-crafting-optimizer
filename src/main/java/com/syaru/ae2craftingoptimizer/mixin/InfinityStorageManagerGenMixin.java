package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.runtime.ledger.InfinityData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M3: every change of the ExtendedAE Plus 1.5.5 UUID table ({@code cells} is private and written only
 * by {@code updateCell} and {@code removeCell}) and every new manager invalidates cached storages. Applied with
 * {@code InfinityCellTrackingMixin} only where the 1.5.5 shape matches ({@code InfinityShapes}).
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.util.storage.InfinityStorageManager", remap = false)
public abstract class InfinityStorageManagerGenMixin {
    @Inject(method = {"updateCell", "removeCell"}, at = @At("HEAD"), require = 2)
    private void aco$cellsChanged(CallbackInfo ci) {
        InfinityData.Stores.bump();
    }

    @Inject(method = {"<init>()V", "<init>(Ljava/util/Map;)V"}, at = @At("RETURN"), require = 2)
    private void aco$managerCreated(CallbackInfo ci) {
        InfinityData.Stores.bump();
    }
}
