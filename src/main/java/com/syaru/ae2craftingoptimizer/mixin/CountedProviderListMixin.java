package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.access.CountedProviderListAccess;
import com.syaru.ae2craftingoptimizer.api.batch.CountedPatternBatchTarget;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
    public List<ICraftingProvider> aco$certifiedProviderLap() {
        return providers.getClass() == ArrayList.class && NativeLap.VERIFIED ? List.copyOf(providers) : null;
    }

    private static final class NativeLap {
        private static final String TYPE = "appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList";
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("ae2",
                TYPE.replace('.', '/') + ".class", "8e72f2d608d5f0260933b4e5ec94d4354c0ec71c8034b8a3b0d510ff8d4f8b25")
                && ScopedTransformOwners.matchesPhysical(TYPE, Set.of(ACO + "CountedProviderListMixin"),
                        Set.of(ACO + "CountedProviderListMixin", ACO + "ProviderBulkMembershipMixin"));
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
