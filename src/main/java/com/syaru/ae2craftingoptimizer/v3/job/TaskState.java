package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;

/**
 * Mutable runtime state for a single pattern task inside a {@link UnifiedJob}.
 *
 * <p>Holds exact remaining executions up to {@code 10^1024} directly, completely replacing
 * parent/child {@code long} window slicing.
 */
public final class TaskState {

    /** Version sentinel meaning this task is not currently blocked on CPU inventory. */
    public static final long UNBLOCKED_VERSION = -1L;

    private final int patternId;
    private BigInteger remainingExecutions;
    private int roundRobinCursor;
    private long blockedInventoryVersion;

    /**
     * Creates a task state.
     *
     * @param patternId dense pattern ID
     * @param remainingExecutions positive initial execution count up to {@code 10^1024}
     */
    public TaskState(final int patternId, final BigInteger remainingExecutions) {
        this.patternId = patternId;
        this.remainingExecutions = AmountMath.requirePositiveWithinLimit(
                remainingExecutions, "remainingExecutions");
        this.roundRobinCursor = 0;
        this.blockedInventoryVersion = UNBLOCKED_VERSION;
    }

    public int patternId() {
        return this.patternId;
    }

    public BigInteger remainingExecutions() {
        return this.remainingExecutions;
    }

    public boolean isDone() {
        return this.remainingExecutions.signum() == 0;
    }

    /**
     * Subtracts {@code executedCount} completed executions from this task.
     *
     * @param executedCount positive executions completed in this batch
     */
    public void decrementByLong(final long executedCount) {
        if (executedCount <= 0L) {
            return;
        }
        final BigInteger next = this.remainingExecutions.subtract(BigInteger.valueOf(executedCount));
        this.remainingExecutions = next.signum() <= 0 ? BigInteger.ZERO : next;
    }

    public int roundRobinCursor() {
        return this.roundRobinCursor;
    }

    /**
     * Advances the provider round-robin cursor cleanly modulo {@code providerCount}.
     *
     * @param steps non-negative advance steps
     * @param providerCount positive number of providers serving this pattern
     */
    public void advanceCursor(final long steps, final int providerCount) {
        if (providerCount <= 1 || steps <= 0L) {
            return;
        }
        final long mod = (this.roundRobinCursor + (steps % providerCount)) % providerCount;
        this.roundRobinCursor = (int) mod;
    }

    public long blockedInventoryVersion() {
        return this.blockedInventoryVersion;
    }

    public void markBlockedAtVersion(final long inventoryVersion) {
        this.blockedInventoryVersion = inventoryVersion;
    }

    public void clearBlockedVersion() {
        this.blockedInventoryVersion = UNBLOCKED_VERSION;
    }
}
