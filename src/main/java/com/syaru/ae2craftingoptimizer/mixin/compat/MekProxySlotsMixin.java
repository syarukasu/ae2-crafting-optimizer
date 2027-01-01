package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.ProxySlots;
import mekanism.api.inventory.ISidedItemHandler;
import mekanism.common.capabilities.holder.IHolder;
import mekanism.common.capabilities.proxy.ProxyHandler;
import mekanism.common.capabilities.proxy.ProxyItemHandler;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** What a face's item handler stands for ({@link ProxySlots}); nothing of the handler is changed. */
@Mixin(value = ProxyItemHandler.class, remap = false)
public abstract class MekProxySlotsMixin extends ProxyHandler implements ProxySlots {
    @Shadow
    @Final
    private ISidedItemHandler inventory;

    private MekProxySlotsMixin(Direction side, IHolder holder) {
        super(side, holder);
    }

    @Override
    public ISidedItemHandler aco$inventory() {
        return inventory;
    }

    @Override
    public Direction aco$side() {
        return side;
    }

    @Override
    public boolean aco$closed() {
        return readOnly || readOnlyInsert.getAsBoolean();
    }
}
