package com.syaru.ae2craftingoptimizer.mekanism;

import mekanism.api.AutomationType;
import net.minecraft.core.Direction;
import net.minecraftforge.fluids.FluidStack;

/** Read-only admission ports for the standard single-tank fluid input. */
public final class MekanismFluidAdmission {
    private MekanismFluidAdmission() {}

    public interface Proxy {
        int aco$liveFluidRoom(FluidStack offered);
    }

    public interface Permission {
        boolean aco$allowsFluidInput(int slot, Direction side);
    }

    public interface Tank {
        int aco$fluidInputRoom(FluidStack offered, AutomationType automation);
    }
}
