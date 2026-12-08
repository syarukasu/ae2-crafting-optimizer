package com.syaru.ae2craftingoptimizer.api;

import com.syaru.ae2craftingoptimizer.runtime.CpuWaiting;

/** A crafting CPU logic (AE2 or Advanced AE) whose {@code waitingFor} keys are mirrored exactly. */
public interface CpuWaitingHost {
    CpuWaiting aco$cpuWaiting();

    boolean aco$hasJob();

    /** The executing job, or null. */
    Object aco$job();
}
