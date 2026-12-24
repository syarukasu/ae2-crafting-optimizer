package com.syaru.ae2craftingoptimizer.compat.mekanism;

import mekanism.api.chemical.gas.GasStack;
import mekanism.api.chemical.gas.IGasTank;
import mekanism.api.chemical.infuse.IInfusionTank;
import mekanism.api.chemical.infuse.InfusionStack;
import mekanism.api.energy.IEnergyContainer;
import mekanism.api.fluid.IExtendedFluidTank;
import mekanism.api.math.FloatingLong;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.fluids.FluidStack;

/**
 * Tanks that answer only whether they are empty. Plain classes, not {@link java.lang.reflect.Proxy} instances: a proxy
 * class initializes every type in its methods' signatures, and {@code GasStack}'s static {@code EMPTY} needs Forge's
 * registries, which a fixture does not have. Loading these classes initializes none of the stack types.
 */
final class MekanismFakeTanks {
    private MekanismFakeTanks() {
    }

    static Object of(Class<?> type, boolean empty) {
        if (type == IGasTank.class) {
            return new Gas(empty);
        }
        if (type == IInfusionTank.class) {
            return new Infusion(empty);
        }
        if (type == IExtendedFluidTank.class) {
            return new Fluid(empty);
        }
        return new Energy(empty);
    }

    private record Gas(boolean empty) implements IGasTank {
        @Override public boolean isEmpty() { return empty; }
        @Override public GasStack getStack() { throw new UnsupportedOperationException("getStack"); }
        @Override public void setStack(GasStack stack) { throw new UnsupportedOperationException("setStack"); }
        @Override public void setStackUnchecked(GasStack stack) { throw new UnsupportedOperationException("set"); }
        @Override public long getCapacity() { throw new UnsupportedOperationException("getCapacity"); }
        @Override public boolean isValid(GasStack stack) { throw new UnsupportedOperationException("isValid"); }
        @Override public void onContentsChanged() { throw new UnsupportedOperationException("onContentsChanged"); }
    }

    private record Infusion(boolean empty) implements IInfusionTank {
        @Override public boolean isEmpty() { return empty; }
        @Override public InfusionStack getStack() { throw new UnsupportedOperationException("getStack"); }
        @Override public void setStack(InfusionStack stack) { throw new UnsupportedOperationException("setStack"); }
        @Override public void setStackUnchecked(InfusionStack stack) { throw new UnsupportedOperationException("set"); }
        @Override public long getCapacity() { throw new UnsupportedOperationException("getCapacity"); }
        @Override public boolean isValid(InfusionStack stack) { throw new UnsupportedOperationException("isValid"); }
        @Override public void onContentsChanged() { throw new UnsupportedOperationException("onContentsChanged"); }
    }

    private record Fluid(boolean empty) implements IExtendedFluidTank {
        @Override public boolean isEmpty() { return empty; }
        @Override public FluidStack getFluid() { throw new UnsupportedOperationException("getFluid"); }
        @Override public int getFluidAmount() { throw new UnsupportedOperationException("getFluidAmount"); }
        @Override public int getCapacity() { throw new UnsupportedOperationException("getCapacity"); }
        @Override public boolean isFluidValid(FluidStack stack) { throw new UnsupportedOperationException("valid"); }
        @Override public void setStack(FluidStack stack) { throw new UnsupportedOperationException("setStack"); }
        @Override public void setStackUnchecked(FluidStack stack) { throw new UnsupportedOperationException("set"); }
        @Override public void onContentsChanged() { throw new UnsupportedOperationException("onContentsChanged"); }
        @Override public void deserializeNBT(CompoundTag nbt) { throw new UnsupportedOperationException("nbt"); }
    }

    private record Energy(boolean empty) implements IEnergyContainer {
        @Override public boolean isEmpty() { return empty; }
        @Override public FloatingLong getEnergy() { throw new UnsupportedOperationException("getEnergy"); }
        @Override public void setEnergy(FloatingLong energy) { throw new UnsupportedOperationException("setEnergy"); }
        @Override public FloatingLong getMaxEnergy() { throw new UnsupportedOperationException("getMaxEnergy"); }
        @Override public void onContentsChanged() { throw new UnsupportedOperationException("onContentsChanged"); }
        @Override public void deserializeNBT(CompoundTag nbt) { throw new UnsupportedOperationException("nbt"); }
    }
}
