package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

/**
 * A target's fluid tanks as its Forge fluid handler shows them, the handler AE2's external storage fills. One per
 * provider side, rebound each server tick; the fluid stacks its validity checks need are kept per key, however many
 * fluids its patterns name, so a read allocates nothing once the pattern's keys were seen.
 */
final class ForgeTanks implements TargetCells {
    /** The validity check's stack of each fluid key seen, made once: as many as the provider's patterns name. */
    private final Object2ObjectOpenHashMap<AEFluidKey, FluidStack> probes = new Object2ObjectOpenHashMap<>();
    private IFluidHandler handler;
    /** Whether the copy readied last ({@link #prepare}) has two fluid keys or more: they are the tank keys. */
    private boolean active;

    ForgeTanks bind(IFluidHandler fluids) {
        this.handler = fluids;
        this.active = false;
        return this;
    }

    @Override
    public int prepare(CopyInputs inputs) {
        int fluids = 0;
        for (int key = 0; key < inputs.size(); key++) {
            fluids += inputs.key(key) instanceof AEFluidKey ? 1 : 0;
        }
        active = fluids > 1;
        return active ? fluids : 0;
    }

    @Override
    public boolean tankKey(AEKey key) {
        return active && key instanceof AEFluidKey;
    }

    @Override
    public int shape() {
        return TANKS;
    }

    @Override
    public int tanks() {
        return handler.getTanks();
    }

    @Override
    public long tankAmount(int tank) {
        return handler.getFluidInTank(tank).getAmount();
    }

    @Override
    public long tankCapacity(int tank) {
        return handler.getTankCapacity(tank);
    }

    @Override
    public boolean tankHolds(int tank, AEKey key) {
        return AEFluidKey.matches(key, handler.getFluidInTank(tank));
    }

    @Override
    public boolean tankAccepts(int tank, AEKey key) {
        return key instanceof AEFluidKey fluid && handler.isFluidValid(tank, probe(fluid));
    }

    /** A stack of one unit of {@code fluid} for the validity check, made once per key. */
    private FluidStack probe(AEFluidKey fluid) {
        FluidStack probe = probes.get(fluid);
        if (probe == null) {
            probe = fluid.toStack(1);
            probes.put(fluid, probe);
        }
        return probe;
    }
}
