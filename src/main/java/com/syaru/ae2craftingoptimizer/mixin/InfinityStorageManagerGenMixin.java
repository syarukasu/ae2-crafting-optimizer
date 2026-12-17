package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.runtime.InfinityStores;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M3: every change of the ExtendedAE Plus UUID table through {@code updateCell} and {@code removeCell}, and
 * every new manager, invalidates cached storages.
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.util.storage.InfinityStorageManager", remap = false)
public abstract class InfinityStorageManagerGenMixin {
    @Inject(method = {"updateCell", "removeCell"}, at = @At("HEAD"), require = 2)
    private void aco$cellsChanged(CallbackInfo ci) {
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
