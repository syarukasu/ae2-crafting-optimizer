package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.inv.ChildCraftingSimulationState;
import appeng.crafting.inv.CraftingSimulationState;
import com.syaru.ae2craftingoptimizer.mixin.CraftingCalculationAccessor;
import com.syaru.ae2craftingoptimizer.mixin.NetworkSimulationStateAccessor;

/** A calculation of AE2's read through ACO's accessors. */
record MixinCalculation(CraftingCalculation job, CraftingCalculationAccessor access, NetworkSimulationStateAccessor network,
        boolean craftLess) implements AeCalculation {
    /** {@code job} through the accessors, or null where they are not applied. */
    static MixinCalculation of(CraftingCalculation job, boolean craftLess) {
        if (job instanceof CraftingCalculationAccessor access
                && access.aco$networkInv() instanceof NetworkSimulationStateAccessor network) {
            return new MixinCalculation(job, access, network, craftLess);
        }
        return null;
    }

    @Override
    public KeyCounter stock() {
        return network.aco$list();
    }

    @Override
    public long amount() {
        return access.aco$requestedAmount();
    }

    @Override
    public CraftingSimulationState state() {
        return new ChildCraftingSimulationState(access.aco$networkInv());
    }

    @Override
    public void simulate(boolean simulate) {
        access.aco$setSimulate(simulate);
    }

    @Override
    public ICraftingPlan runAe2() {
        return job.run();
    }
}
