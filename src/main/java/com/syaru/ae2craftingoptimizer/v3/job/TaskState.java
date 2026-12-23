package com.syaru.ae2craftingoptimizer.v3.job;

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
    private final TaskRows rows;
    private final int row;
    private final SlotBudget budget;
    private int roundRobinCursor;

    /**
     * Creates a task state.
     *
     * @param patternId dense pattern ID
     * @param remainingExecutions positive initial execution count up to {@code 10^1024}
     */
    public TaskState(final int patternId, final BigInteger remainingExecutions) {
        this(patternId, remainingExecutions, new TaskRows(1));
    }

    TaskState(int patternId, BigInteger remainingExecutions, TaskRows rows) {
        this(patternId, remainingExecutions, rows, null);
    }

    TaskState(int patternId, BigInteger remainingExecutions, TaskRows rows, SlotBudget budget) {
        this.patternId = patternId;
        this.rows = rows;
        this.row = rows.append(remainingExecutions);
        this.budget = budget;
    }

    /** What its slots may still take, per key, as the plan chose; null where the plan did not say. */
    public SlotBudget budget() {
        return this.budget;
    }

    public int patternId() {
        return this.patternId;
    }

    /** The exact remaining executions (allocates; the hot path reads {@link #remainingClamped}). */
    public BigInteger remainingExecutions() {
        return rows.exact(row);
    }

    /** The remaining executions, or {@link Long#MAX_VALUE} beyond a long, without allocating. */
    public long remainingClamped() {
        return rows.clamped(row);
    }

    public boolean isDone() {
        return rows.clamped(row) == 0L;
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
        rows.subtract(row, executedCount);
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
        return rows.inventory(row);
    }

    public long blockedNetworkVersion() {
        return rows.storage(row);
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
        rows.block(row, keyId, inventoryVersion, networkVersion);
    }

    /** The key the task waits for, or -1 when it waits on the whole inventory and storage. */
    public int blockerKeyId() {
        return rows.blocker(row);
    }

    /**
     * Whether the task waits for materials and nothing it could use changed since.
     *
     * @param inventoryVersion the job inventory's version now
     * @param networkVersion the network storage's version now
     * @return {@code true} if it can be skipped
     */
    public boolean isBlockedAt(final long inventoryVersion, final long networkVersion) {
        return rows.inventory(row) == inventoryVersion && rows.storage(row) == networkVersion;
    }

    public void clearBlockedVersion() {
        if (blockedInventoryVersion() != UNBLOCKED_VERSION || blockedNetworkVersion() != UNBLOCKED_VERSION
                || blockerKeyId() != -1) {
            markBlockedOn(-1, UNBLOCKED_VERSION, UNBLOCKED_VERSION);
        }
    }
}
