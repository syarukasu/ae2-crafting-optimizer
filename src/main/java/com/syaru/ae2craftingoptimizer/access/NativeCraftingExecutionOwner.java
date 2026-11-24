package com.syaru.ae2craftingoptimizer.access;

import appeng.crafting.inv.ICraftingInventory;
import org.jetbrains.annotations.Nullable;

/** The AE2 or AdvancedAE job and inventory already owned by the calling CPU. */
public interface NativeCraftingExecutionOwner {
    @Nullable Object aco$getExecutingJob();

    ICraftingInventory aco$getCraftingInventory();
}
