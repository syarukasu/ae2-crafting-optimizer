package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

/**
 * A target's fluid tanks as its Forge fluid handler shows them, the handler AE2's external storage fills. One per
 * provider side, rebound each server tick; the fluid stacks its validity checks need are kept per key, so a read
 * allocates nothing once the pattern's keys were seen.
 */
final class ForgeTanks implements TargetCells {
    private static final int PROBES = 8;
    private final AEKey[] probeKeys = new AEKey[PROBES];
    private final FluidStack[] probes = new FluidStack[PROBES];
    private IFluidHandler handler;
    private int next;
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
        for (int i = 0; i < PROBES; i++) {
            if (probeKeys[i] == fluid) {
                return probes[i];
            }
        }
        int slot = next;
        next = (next + 1) % PROBES;
        probeKeys[slot] = fluid;
        probes[slot] = fluid.toStack(1);
        return probes[slot];
    }
}
