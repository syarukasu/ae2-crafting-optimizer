package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.access.CountedProviderListAccess;
import com.syaru.ae2craftingoptimizer.api.batch.CountedPatternBatchTarget;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList", remap = false)
public abstract class CountedProviderListMixin implements CountedProviderListAccess {
    @Shadow @Final private List<ICraftingProvider> providers;

    @Override
    public List<ICraftingProvider> aco$copyProviderOrderWithoutRotation() {
        return List.copyOf(providers);
    }

    @Override
    public int aco$countedProviderCount() {
        for (var provider : providers) {
            if (!(provider instanceof CountedPatternBatchTarget)) {
                return -1;
            }
        }
        return providers.size();
    }
}
