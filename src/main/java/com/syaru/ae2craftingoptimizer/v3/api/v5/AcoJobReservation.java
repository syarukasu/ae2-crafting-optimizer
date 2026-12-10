package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * One job's exact storage reservation on a CPU or quantum computer.
 *
 * @param jobId the job's id
 * @param subSlotId the CPU's slot id in v5 snapshots
 * @param standardCraft whether the job is a standard craft (else an ACO order)
 * @param targetKeyId the key id of the job's target
 * @param reservedBytes the exact bytes the job reserves
 * @param remainingTarget how much of the target is left
 */
public record AcoJobReservation(UUID jobId, int subSlotId, boolean standardCraft, int targetKeyId,
        BigInteger reservedBytes, BigInteger remainingTarget) {
    public AcoJobReservation {
        Objects.requireNonNull(jobId, "jobId");
        AcoAmounts.nonNegative(reservedBytes, "reservedBytes");
        AcoAmounts.nonNegative(remainingTarget, "remainingTarget");
    }

    public boolean isStandardCraft() {
        return standardCraft;
    }
}
