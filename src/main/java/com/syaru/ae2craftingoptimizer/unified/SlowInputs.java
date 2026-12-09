package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import net.minecraft.world.level.Level;

/**
 * One slow-lane push's inputs, taken from the job's inventory once by AE2's own
 * {@link CraftingCpuHelper#extractPatternInputs} (substitutes, fuzzy variants and container items chosen
 * exactly as on an AE2 CPU) and pushed as taken: the readiness check and the push share the one search
 * and the one extraction. A provider that refuses leaves them held for the next provider, as AE2's
 * loop would offer the same inputs; whatever no provider took goes back with {@link #release}.
 */
final class SlowInputs {
    private final JobInventory inventory;
    private final KeyCounter outputs = new KeyCounter();
    private final KeyCounter containers = new KeyCounter();
    private KeyCounter[] inputs;
    private int patternId = -1;

    SlowInputs(JobInventory inventory) {
        this.inventory = inventory;
    }

    /** Takes one push of {@code details} unless already held for {@code id}; whether its inputs are held. */
    boolean take(int id, IPatternDetails details, Level level) {
        if (inputs != null && patternId == id) {
            return true;
        }
        release();
        outputs.clear();
        containers.clear();
        inputs = CraftingCpuHelper.extractPatternInputs(details, inventory, level, outputs, containers);
        patternId = inputs == null ? -1 : id;
        return inputs != null;
    }

    /** The held inputs (after a successful {@link #take}). */
    KeyCounter[] inputs() {
        return inputs;
    }

    /** What the held push returns: the pattern's outputs. */
    KeyCounter outputs() {
        return outputs;
    }

    /** What the held push returns: the container items left by its inputs (buckets, tools). */
    KeyCounter containers() {
        return containers;
    }

    /** The held inputs went to a provider: they are no longer the job's. */
    void pushed() {
        inputs = null;
        patternId = -1;
    }

    /** Puts inputs no provider took back into the job's inventory. */
    void release() {
        if (inputs != null) {
            CraftingCpuHelper.reinjectPatternInputs(inventory, inputs);
            pushed();
        }
    }
}
