package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.plan.PlanHeader;
import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * Identity and target progress metadata for a {@link UnifiedJob}.
 */
public final class JobMeta {

    private final UUID jobId;
    private final int cpuSlotId;
    private final int targetKeyId;
    private final BigInteger totalTarget;
    /** Reads dominate writes. Only the save codec needs the complementary completed count. */
    private BigInteger outstanding;
    private final long startedGameTick;

    /**
     * Creates job metadata.
     *
     * @param jobId unique job UUID
     * @param cpuSlotId unified CPU or quantum computer slot identifier
     * @param target final requested key ID and quantity (up to {@code 10^1024})
     * @param startedGameTick server game tick when submitted
     */
    public JobMeta(
            final UUID jobId,
            final int cpuSlotId,
            final PlanHeader target,
            final long startedGameTick) {
        this.jobId = Objects.requireNonNull(jobId, "jobId");
        this.cpuSlotId = cpuSlotId;
        this.targetKeyId = target.targetKeyId();
        this.totalTarget = AmountMath.requirePositiveWithinLimit(target.requestedAmount(), "totalTarget");
        this.outstanding = this.totalTarget;
        this.startedGameTick = startedGameTick;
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

    public BigInteger totalTarget() {
        return this.totalTarget;
    }

    public BigInteger completedTarget() {
        return this.totalTarget.subtract(this.outstanding);
    }

    public BigInteger remainingTarget() {
        return this.outstanding;
    }

    public long startedGameTick() {
        return this.startedGameTick;
    }

    /** The job as add-ons see it at {@code currentTick}. */
    public AcoJobSnapshot snapshot(final long currentTick) {
        return new AcoJobSnapshot(this.jobId, this.cpuSlotId, this.targetKeyId, this.totalTarget, this.outstanding,
                currentTick - this.startedGameTick);
    }

    /**
     * Advances completed final-output count up to {@link #totalTarget()}.
     *
     * @param delta positive delivered final-output amount
     */
    public void addCompleted(final BigInteger delta) {
        AmountMath.requireNonNegativeWithinLimit(delta, "delta");
        this.outstanding = delta.compareTo(this.outstanding) >= 0 ? BigInteger.ZERO : this.outstanding.subtract(delta);
    }
}
