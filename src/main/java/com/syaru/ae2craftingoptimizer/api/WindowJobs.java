package com.syaru.ae2craftingoptimizer.api;

import java.util.UUID;

/** A cluster running each job on its own sub-CPU: hears when one of them ends. */
public interface WindowJobs {
    /** The sub-CPU {@code id} finished its job ({@code success}) or was cancelled. */
    void aco$jobEnded(UUID id, boolean success);
}
