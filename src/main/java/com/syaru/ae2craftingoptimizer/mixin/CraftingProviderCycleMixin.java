package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.api.ProviderCycle;
import java.util.Iterator;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** AE2's round robin over a pattern's providers is one whose place can be read, made anew where AE2 makes its own anew. */
@Mixin(targets = "appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList", remap = false)
public abstract class CraftingProviderCycleMixin implements ProviderCycle {
    @Shadow
    @Final
    private List<ICraftingProvider> providers;
    @Shadow
    private Iterator<ICraftingProvider> cycleIterator;
    @Unique
    private Turn<ICraftingProvider> aco$turn;

    @Override
    public int aco$at() {
        return aco$turn.at();
    }

    @Override
    public void aco$at(int index) {
        aco$turn.at(index);
    }

    @Inject(method = {"<init>", "add", "remove"}, at = @At("TAIL"), require = 3)
    private void aco$changed(CallbackInfo ci) {
        aco$turn = new Turn<>(providers);
        cycleIterator = aco$turn;
    }
}
