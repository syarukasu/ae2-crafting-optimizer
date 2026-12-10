package com.syaru.ae2craftingoptimizer.v3.quantum;

import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * One job's storage reservation on a crafting CPU or quantum computer: its id, the CPU's slot id, how
 * it was ordered, its target key, the exact bytes it reserves and how much of its target is left.
 *
 * @param jobId the job's id
 * @param subSlotId the CPU's slot id in v5 snapshots
 * @param origin how the job was ordered
 * @param targetKeyId the key id of the job's target
 * @param reservedBytes the exact bytes the job reserves
 * @param remainingTarget how much of the target is left
 */
public record JobReservation(UUID jobId, int subSlotId, JobOrigin origin, int targetKeyId,
        BigInteger reservedBytes, BigInteger remainingTarget) {
    public JobReservation {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(origin, "origin");
        requireNonNegative(reservedBytes, "reservedBytes");
        requireNonNegative(remainingTarget, "remainingTarget");
    }

    /** This reservation with {@code remaining} of its target left. */
    public JobReservation withRemaining(final BigInteger remaining) {
        return new JobReservation(jobId, subSlotId, origin, targetKeyId, reservedBytes, remaining);
    }

    private static void requireNonNegative(final BigInteger value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() < 0) {
            throw new IllegalArgumentException(name + " must be non-negative: " + value);
        }
    }
}
