package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.KeyCounter;
import net.minecraft.world.level.Level;

/** A crafting CPU that runs the windows of its big orders. */
public interface WindowHost {
    /** Whether the CPU is formed, powered and on a grid. */
    boolean windowCpuActive();

    /** Whether the CPU runs an AE2 job (the current window). */
    boolean windowJobRunning();

    long windowFreeBytes();

    /** AE2's cached view of the network's stock. */
    KeyCounter windowStock();

    ICraftingService windowCrafting();

    Level windowLevel();

    /** Submits a window to this CPU; whether AE2 accepted it. */
    boolean windowSubmit(ICraftingPlan plan);
}
