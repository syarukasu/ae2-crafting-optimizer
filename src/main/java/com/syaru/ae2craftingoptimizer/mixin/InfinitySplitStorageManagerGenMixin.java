package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.runtime.InfinityStores;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M3: every change of the ExtendedAE Plus 1.6.4 UUID table ({@code cells} is private and written only by
 * {@code updateCell}, {@code removeCell} and {@code getOrCreateCell}, which also move its revision) and every new
 * manager invalidates cached storages. Applied with {@code InfinitySplitCellTrackingMixin} only where the 1.6.4 shape
 * matches ({@code InfinityShapes}).
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.util.storage.InfinityStorageManager", remap = false)
public abstract class InfinitySplitStorageManagerGenMixin {
    @Inject(method = {"updateCell", "removeCell"}, at = @At("HEAD"), require = 2)
    private void aco$cellsChanged(CallbackInfo ci) {
        InfinityStores.bump();
    }

    /** Creates the storage of a UUID that had none, without {@code updateCell}. */
    @Inject(method = "getOrCreateCell", at = @At("HEAD"), require = 1)
    private void aco$cellCreated(CallbackInfoReturnable<Object> cir) {
        InfinityStores.bump();
    }

    @Inject(method = {
            "<init>()V",
            "<init>(Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;)V"
    }, at = @At("RETURN"), require = 2)
    private void aco$managerCreated(CallbackInfo ci) {
        InfinityStores.bump();
    }
}
