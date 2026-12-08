package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGridNode;
import appeng.me.service.helpers.NetworkCraftingProviders;
import com.syaru.ae2craftingoptimizer.api.ProviderGeneration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Counts the changes of a grid's crafting providers: a node joining or leaving, and a provider
 * refreshing its patterns (AE2 removes and re-adds it). A v3 job's cached provider list of a pattern
 * stays valid while this generation is unchanged.
 */
@Mixin(value = NetworkCraftingProviders.class, remap = false)
public abstract class NetworkCraftingProvidersGenerationMixin implements ProviderGeneration {
    @Unique
    private long aco$generation;

    @Override
    public long aco$generation() {
        return aco$generation;
    }

    @Inject(method = "addProvider", at = @At("TAIL"), require = 1)
    private void aco$added(IGridNode node, CallbackInfo ci) {
        aco$generation++;
    }

    @Inject(method = "removeProvider", at = @At("TAIL"), require = 1)
    private void aco$removed(IGridNode node, CallbackInfo ci) {
        aco$generation++;
    }
}
