package com.syaru.ae2craftingoptimizer.bridge.gtceu;

import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableItemStackHandler;
import com.gregtechceu.gtceu.api.transfer.fluid.CustomFluidTank;
import com.gregtechceu.gtceu.api.transfer.item.CustomItemStackHandler;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.ItemHandlerHelper;

/** Receiver-owned capacity and filters. A negative result leaves the lane to native AE2. */
final class GtLiveAdmission {
    private GtLiveAdmission() {}

    static int itemRoom(NotifiableItemStackHandler trait, int slot, ItemStack offered) {
        var storage = trait.storage;
        if (trait.getClass() != NotifiableItemStackHandler.class || storage.getClass() != CustomItemStackHandler.class) {
            return -1;
        }
        if (!trait.canCapInput() || offered.isEmpty() || !storage.isItemValid(slot, offered)) return 0;
        var held = storage.getStackInSlot(slot);
        if (!held.isEmpty() && !ItemHandlerHelper.canItemStacksStack(offered, held)) return 0;
        return Math.max(0, Math.min(storage.getSlotLimit(slot), offered.getMaxStackSize()) - held.getCount());
    }

    static int fluidRoom(NotifiableFluidTank trait, FluidStack offered) {
        var tanks = trait.getStorages();
        if (trait.getClass() != NotifiableFluidTank.class || tanks.length != 1
                || tanks[0].getClass() != CustomFluidTank.class) return -1;
        var tank = tanks[0];
        if (!trait.canCapInput() || offered.isEmpty() || !tank.isFluidValid(offered)) return 0;
        var held = tank.getFluid();
        if (!held.isEmpty() && !held.isFluidEqual(offered)) return 0;
        return Math.max(0, tank.getCapacity() - held.getAmount());
    }
}
