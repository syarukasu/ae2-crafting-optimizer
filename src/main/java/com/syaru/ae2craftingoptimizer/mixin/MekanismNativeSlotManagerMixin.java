package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import mekanism.common.capabilities.holder.IHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.resolver.manager.CapabilityHandlerManager", remap = false)
public interface MekanismNativeSlotManagerMixin extends MekanismNativeSlotAccess.Manager {
    @Override
    @Accessor("holder")
    IHolder aco$itemHolder();
}
