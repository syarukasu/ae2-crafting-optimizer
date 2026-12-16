package com.syaru.ae2craftingoptimizer.compat;

import it.unimi.dsi.fastutil.objects.Object2LongOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

/** One internal slot of GTCEu's ME pattern buffer: where a push of its pattern is kept. */
public interface GtSlotAccess {
    /** The slot's item amounts, keyed by stacks of one compared without their count. */
    Object2LongOpenCustomHashMap<ItemStack> aco$gtItems();

    /** The slot's fluid amounts, keyed by stacks of one. */
    Object2LongOpenHashMap<FluidStack> aco$gtFluids();

    /** The slot's own {@code onContentsChanged}: its views dropped and its listeners told. */
    void aco$gtChanged();
}
