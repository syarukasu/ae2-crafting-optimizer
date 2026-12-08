package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.KeyCounter;
import java.util.Set;
import net.minecraft.world.level.Level;

/** A crafting CPU that runs the windows of its big orders. */
public interface WindowHost {
    /** Whether the CPU was taken apart; its orders live on in the re-formed CPU's saved state. */
    boolean windowCpuGone();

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

    /** The one id in {@code after} that is not in {@code before} (a new sub-CPU), or null. */
    static Object added(Set<?> before, Set<?> after) {
        Object found = null;
        for (Object id : after) {
            if (!before.contains(id)) {
                found = id;
            }
        }
        return found;
    }
}
