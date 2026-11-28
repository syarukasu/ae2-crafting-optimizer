package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismDirectIngress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The plugin connects this accessor at the original provider admission boundary. */
@Mixin(value = PatternProviderLogic.class, remap = false)
public interface MekanismDirectProviderMixin extends MekanismDirectIngress.Provider {
    @Override
    @Invoker("addToSendList")
    void aco$directRemainder(AEKey key, long amount);
}
