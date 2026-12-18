package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.NetworkCraftingSimulationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The stock a calculation's network state copied from the grid when AE2 built it. */
@Mixin(value = NetworkCraftingSimulationState.class, remap = false)
public interface NetworkSimulationStateAccessor {
    @Accessor("list")
    KeyCounter aco$list();
}
