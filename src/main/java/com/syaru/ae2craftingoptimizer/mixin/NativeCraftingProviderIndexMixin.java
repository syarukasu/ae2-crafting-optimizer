package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.MekanismIngressProfile;
import com.syaru.ae2craftingoptimizer.optimization.NativeCraftingProviderIndex;
import java.util.HashMap;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "appeng.me.service.helpers.NetworkCraftingProviders", remap = false)
public abstract class NativeCraftingProviderIndexMixin {
    @Shadow @Final @Mutable private Map<IPatternDetails, Iterable<ICraftingProvider>> craftingMethods;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1)
    private void aco$useProviderIndex(CallbackInfo ci) {
        if (ACOConfig.nativeExecutionQueriesEnabled() && MekanismIngressProfile.enabled("providerIndex")
                && MekanismIngressProfile.verified(getClass()) && craftingMethods.getClass() == HashMap.class
                && craftingMethods.isEmpty()) {
            craftingMethods = new NativeCraftingProviderIndex();
        }
    }
}
