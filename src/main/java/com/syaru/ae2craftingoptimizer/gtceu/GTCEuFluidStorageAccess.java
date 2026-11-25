package com.syaru.ae2craftingoptimizer.gtceu;

import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.transfer.fluid.CustomFluidTank;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Optional contract for the single-tank simulation in the pinned GTCEu build. */
public final class GTCEuFluidStorageAccess {
    private static final boolean PINNED_VERSION = isPinnedVersion();

    private GTCEuFluidStorageAccess() {
    }

    public static boolean isExtractableSingleTank(IFluidHandler handler, FluidStack stack) {
        if (!PINNED_VERSION || handler.getClass() != NotifiableFluidTank.class) return false;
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

    private static boolean isPinnedVersion() {
        var mods = ModList.get();
        return mods != null && mods.getModContainerById("gtceu")
                .map(container -> "7.5.3".equals(container.getModInfo().getVersion().toString()))
                .orElse(false);
    }
}
