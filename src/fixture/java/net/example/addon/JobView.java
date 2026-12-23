package net.example.addon;

import appeng.crafting.execution.ExecutingCraftingJob;

/** The add-on's way to a logic's job and to ending it. */
public interface JobView {
    ExecutingCraftingJob addon$job();

    void addon$finish(boolean success);

    long addon$awaitedByHand();
}
