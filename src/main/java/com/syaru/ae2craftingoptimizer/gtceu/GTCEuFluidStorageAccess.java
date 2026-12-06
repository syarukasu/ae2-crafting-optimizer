package com.syaru.ae2craftingoptimizer.gtceu;

import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.transfer.fluid.CustomFluidTank;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Used only by the mixin registered after verification of the GTCEu tank implementations. */
public final class GTCEuFluidStorageAccess {
    private GTCEuFluidStorageAccess() {
    }

    public static boolean isExtractableSingleTank(IFluidHandler handler, FluidStack stack) {
        if (handler.getClass() != NotifiableFluidTank.class) return false;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread()) return false;
        var source = (NotifiableFluidTank) handler;
        if (source.getTanks() != 1) return false;
        var storages = source.getStorages();
        if (storages.length != 1) return false;
        var tank = storages[0];
        return tank != null && tank.getClass() == CustomFluidTank.class && tank.getFluid() == stack
                && source.canCapOutput();
    }
}
