package com.syaru.ae2craftingoptimizer.v3.api.v5;

import com.syaru.ae2craftingoptimizer.v3.job.JobMeta;
import java.math.BigInteger;
import java.util.UUID;

/**
 * Immutable snapshot of one active job returned by {@link AcoUnifiedApi}.
 *
 * <p>Covers both small and {@code 10^1024} jobs uniformly so AQE / InsaneAE never need to
 * subtract window counts or distinguish normal vs. big job lists.</p>
 */
public final class AcoJobSnapshot {
    private final UUID jobId;
    private final int cpuSlotId;
    private final int targetKeyId;
    private final BigInteger totalAmount;
    private final BigInteger remainingAmount;
    private final long elapsedTicks;

    /**
     * Captures {@code meta} at {@code currentTick}.
     *
     * @param meta live job metadata
     * @param currentTick current server game tick
     */
    public AcoJobSnapshot(final JobMeta meta, final long currentTick) {
        this.jobId = meta.jobId();
        this.cpuSlotId = meta.cpuSlotId();
        this.targetKeyId = meta.targetKeyId();
        this.totalAmount = meta.totalTarget();
        this.remainingAmount = meta.remainingTarget();
        this.elapsedTicks = Math.max(0L, currentTick - meta.startedGameTick());
    }

    public UUID jobId() {
        return this.jobId;
    }

    public int cpuSlotId() {
        return this.cpuSlotId;
    }

    public int targetKeyId() {
        return this.targetKeyId;
    }

    public BigInteger totalAmount() {
        return this.totalAmount;
    }

    public BigInteger remainingAmount() {
        return this.remainingAmount;
    }

    public long elapsedTicks() {
        return this.elapsedTicks;
    }
}
