package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.ProviderCycle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The round robin of ACO's engine over a pattern's providers, dropped where AE2 starts its own cycle anew. */
@Mixin(targets = "appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList", remap = false)
public abstract class CraftingProviderCycleMixin implements ProviderCycle {
    @Unique
    private Object aco$next;

    @Override
    public Object aco$next() {
        return aco$next;
    }

    @Override
    public void aco$next(Object provider) {
        aco$next = provider;
    }

    @Inject(method = {"add", "remove"}, at = @At("TAIL"), require = 2)
    private void aco$changed(CallbackInfo ci) {
        aco$next = null;
    }
}
