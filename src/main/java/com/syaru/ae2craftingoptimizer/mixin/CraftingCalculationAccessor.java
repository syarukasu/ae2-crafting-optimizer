package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.CraftingCalculation;
import appeng.crafting.inv.NetworkCraftingSimulationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What ACO reads of a calculation AE2 built (its stock snapshot and order) and the one flag it sets on its plan. */
@Mixin(value = CraftingCalculation.class, remap = false)
public interface CraftingCalculationAccessor {
    @Accessor("networkInv")
    NetworkCraftingSimulationState aco$networkInv();

    @Accessor("requestedAmount")
    long aco$requestedAmount();

    @Accessor("simulate")
    void aco$setSimulate(boolean simulate);
}
