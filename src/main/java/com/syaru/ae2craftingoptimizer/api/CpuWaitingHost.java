package com.syaru.ae2craftingoptimizer.api;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.CpuWaiting;

/** A crafting CPU logic (AE2 or Advanced AE) whose {@code waitingFor} keys are mirrored exactly. */
public interface CpuWaitingHost {
    CpuWaiting aco$cpuWaiting();

    boolean aco$hasJob();

    /** The executing job, or null. */
    Object aco$job();

    /** The logic's own {@code insert}, exactly as {@code CraftingService.insertIntoCpus} calls it. */
    long aco$insert(AEKey what, long amount, Actionable type);
}
