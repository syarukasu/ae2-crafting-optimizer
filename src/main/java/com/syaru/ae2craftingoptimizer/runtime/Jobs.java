package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.JobAccess;

/** Null-safe views of an executing job of AE2 or Advanced AE. */
public final class Jobs {
    private Jobs() {
    }

    /** The live {@code waitingFor} counter of {@code job}, or null without a job. */
    public static KeyCounter waiting(Object job) {
        return job instanceof JobAccess access ? access.aco$waitingFor().list : null;
    }
}
