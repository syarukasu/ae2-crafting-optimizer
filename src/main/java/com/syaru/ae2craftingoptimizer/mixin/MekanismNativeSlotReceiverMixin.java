package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import mekanism.common.capabilities.resolver.manager.ItemHandlerManager;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "mekanism.common.tile.base.TileEntityMekanism", remap = false)
public abstract class MekanismNativeSlotReceiverMixin implements MekanismNativeSlotAccess.Receiver {
    @Shadow private Direction cachedDirection;

    @Override
    public ItemHandlerManager aco$verifiedItemManager() { return null; }

    @Override
    public Direction aco$cachedDirection() { return cachedDirection; }
}
