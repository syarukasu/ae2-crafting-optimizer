package com.syaru.ae2craftingoptimizer.v3.job;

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
    private BigInteger completedTarget;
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
        this.completedTarget = BigInteger.ZERO;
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
        return this.completedTarget;
    }

    public BigInteger remainingTarget() {
        final BigInteger rem = this.totalTarget.subtract(this.completedTarget);
        return rem.signum() > 0 ? rem : BigInteger.ZERO;
    }

    public long startedGameTick() {
        return this.startedGameTick;
    }

    /**
     * Advances completed final-output count up to {@link #totalTarget()}.
     *
     * @param delta positive delivered final-output amount
     */
    public void addCompleted(final BigInteger delta) {
        AmountMath.requireNonNegativeWithinLimit(delta, "delta");
        final BigInteger next = this.completedTarget.add(delta);
        this.completedTarget = next.compareTo(this.totalTarget) > 0 ? this.totalTarget : next;
    }
}
