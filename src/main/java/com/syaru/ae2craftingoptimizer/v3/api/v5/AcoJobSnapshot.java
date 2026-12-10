package com.syaru.ae2craftingoptimizer.v3.api.v5;

import com.syaru.ae2craftingoptimizer.v3.job.JobMeta;
import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable snapshot of one live job on the unified engine.
 *
 * @param jobId the job's id
 * @param cpuSlotId the CPU's slot id
 * @param targetKeyId the key id of the job's target
 * @param totalAmount the whole target
 * @param remainingAmount how much of the target is left
 * @param elapsedTicks ticks since the job started, never negative
 */
public record AcoJobSnapshot(UUID jobId, int cpuSlotId, int targetKeyId, BigInteger totalAmount,
        BigInteger remainingAmount, long elapsedTicks) {

    public AcoJobSnapshot(final JobMeta meta, final long currentTick) {
        this(meta.jobId(), meta.cpuSlotId(), meta.targetKeyId(), meta.totalTarget(), meta.remainingTarget(),
                currentTick - meta.startedGameTick());
    }

    public AcoJobSnapshot {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(totalAmount, "totalAmount");
        Objects.requireNonNull(remainingAmount, "remainingAmount");
        elapsedTicks = Math.max(0L, elapsedTicks);
    }
}
