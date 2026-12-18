package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

/** A Forge fluid handler as {@link TankView}: its tanks, read live. Keys of other types are accepted by none. */
final class FluidTanks implements TankView {
    private final IFluidHandler handler;

    private FluidTanks(IFluidHandler handler) {
        this.handler = handler;
    }

    static TankView of(IFluidHandler handler) {
        return handler == null ? null : new FluidTanks(handler);
    }

    @Override
    public int tanks() {
        return handler.getTanks();
    }

    @Override
    public AEKey held(int tank) {
        FluidStack fluid = handler.getFluidInTank(tank);
        return fluid.isEmpty() ? null : AEFluidKey.of(fluid);
    }

    @Override
    public long space(int tank) {
        return Math.max(0L, (long) handler.getTankCapacity(tank) - handler.getFluidInTank(tank).getAmount());
    }

    @Override
    public boolean accepts(int tank, AEKey key) {
        return key instanceof AEFluidKey fluid && handler.isFluidValid(tank, fluid.toStack(1));
    }
}
