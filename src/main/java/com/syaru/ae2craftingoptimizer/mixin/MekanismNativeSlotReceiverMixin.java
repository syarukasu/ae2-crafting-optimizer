package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import mekanism.common.capabilities.resolver.manager.ItemHandlerManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "mekanism.common.tile.base.TileEntityMekanism", remap = false)
public abstract class MekanismNativeSlotReceiverMixin implements MekanismNativeSlotAccess.Receiver {
    @Override
    public ItemHandlerManager aco$verifiedItemManager() { return null; }
}
