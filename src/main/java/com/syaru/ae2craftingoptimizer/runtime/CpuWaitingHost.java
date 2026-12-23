package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;

/** A crafting CPU logic (AE2 or Advanced AE) whose {@code waitingFor} keys are mirrored exactly. */
public interface CpuWaitingHost {
    CpuWaiting aco$cpuWaiting();

    boolean aco$hasJob();

    /** Whether another mod's hooks on the logic may take keys no list of its job names: it is then offered every key. */
    default boolean aco$awaitsAside() {
        return false;
    }

    /** The executing job, or null. */
    Object aco$job();

    /** The logic's own {@code insert}, exactly as {@code CraftingService.insertIntoCpus} calls it. */
    long aco$insert(AEKey what, long amount, Actionable type);
}
