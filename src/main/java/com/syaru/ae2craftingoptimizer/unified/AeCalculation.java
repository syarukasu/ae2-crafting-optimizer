package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.inv.CraftingSimulationState;

/** What ACO reads and sets of one calculation AE2 built for one of its orders ({@link NormalOrder}). */
public interface AeCalculation {
    CraftingCalculation job();

    /** The stock AE2's calculation copied from the grid (its network state's list). */
    KeyCounter stock();

    /** The amount AE2 was asked for. */
    long amount();

    /** Whether AE2's strategy is {@code CRAFT_LESS}. */
    boolean craftLess();

    /** A simulation state of AE2's over the calculation's stock. */
    CraftingSimulationState state();

    /** Sets what AE2's plan reports as a simulation. */
    void simulate(boolean simulate);

    /** AE2's own calculation of the order, as AE2 would have run it. */
    ICraftingPlan runAe2();
}
