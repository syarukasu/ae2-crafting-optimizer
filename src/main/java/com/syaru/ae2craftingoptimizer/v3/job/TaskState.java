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
    private final Executions remaining;
    private int roundRobinCursor;
    private long blockedInventoryVersion;
    private long blockedNetworkVersion;
    private int blockerKeyId;

    /**
     * Creates a task state.
     *
     * @param patternId dense pattern ID
     * @param remainingExecutions positive initial execution count up to {@code 10^1024}
     */
    public TaskState(final int patternId, final BigInteger remainingExecutions) {
        this.patternId = patternId;
        this.remaining = new Executions(AmountMath.requirePositiveWithinLimit(
                remainingExecutions, "remainingExecutions"));
        this.roundRobinCursor = 0;
        this.blockedInventoryVersion = UNBLOCKED_VERSION;
        this.blockedNetworkVersion = UNBLOCKED_VERSION;
        this.blockerKeyId = -1;
    }

    public int patternId() {
        return this.patternId;
    }

    /** The exact remaining executions (allocates; the hot path reads {@link #remainingClamped}). */
    public BigInteger remainingExecutions() {
        return this.remaining.exact();
    }

    /** The remaining executions, or {@link Long#MAX_VALUE} beyond a long, without allocating. */
    public long remainingClamped() {
        return this.remaining.clamped();
    }

    public boolean isDone() {
        return this.remaining.isZero();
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
        this.remaining.subtract(executedCount);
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

    public long blockedNetworkVersion() {
        return this.blockedNetworkVersion;
    }

    public void markBlockedAtVersion(final long inventoryVersion) {
        markBlockedAtVersions(inventoryVersion, UNBLOCKED_VERSION);
    }

    /**
     * Marks the task as waiting for materials with no single blocking key (a slot with alternatives or
     * fuzzy matches): it is skipped in O(1) until the job's inventory or the network's storage changes.
     *
     * @param inventoryVersion the job inventory's version now
     * @param networkVersion the network storage's version now
     */
    public void markBlockedAtVersions(final long inventoryVersion, final long networkVersion) {
        markBlockedOn(-1, inventoryVersion, networkVersion);
    }

    /**
     * Marks the task as waiting for one key: it is skipped in O(1) until that key's version in the job's
     * inventory or in the network's storage changes; other keys never wake it.
     *
     * @param keyId the blocking key, or -1 for the whole inventory and storage
     * @param inventoryVersion the version now (the key's, or the whole inventory's)
     * @param networkVersion the version now (the key's, or the whole storage's)
     */
    public void markBlockedOn(final int keyId, final long inventoryVersion, final long networkVersion) {
        this.blockerKeyId = keyId;
        this.blockedInventoryVersion = inventoryVersion;
        this.blockedNetworkVersion = networkVersion;
    }

    /** The key the task waits for, or -1 when it waits on the whole inventory and storage. */
    public int blockerKeyId() {
        return this.blockerKeyId;
    }

    /**
     * Whether the task waits for materials and nothing it could use changed since.
     *
     * @param inventoryVersion the job inventory's version now
     * @param networkVersion the network storage's version now
     * @return {@code true} if it can be skipped
     */
    public boolean isBlockedAt(final long inventoryVersion, final long networkVersion) {
        return this.blockedInventoryVersion == inventoryVersion && this.blockedNetworkVersion == networkVersion;
    }

    public void clearBlockedVersion() {
        markBlockedOn(-1, UNBLOCKED_VERSION, UNBLOCKED_VERSION);
    }
}
