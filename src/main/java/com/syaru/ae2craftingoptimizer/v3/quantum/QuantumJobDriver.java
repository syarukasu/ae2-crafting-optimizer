package com.syaru.ae2craftingoptimizer.v3.quantum;

import java.math.BigInteger;
import java.util.UUID;

/**
 * What {@link QuantumClusterEngine} asks of the CPU it runs on, kept apart from Minecraft, Forge and AE2:
 * run one job for a tick, and the three ways a job leaves the CPU (chunk unload, cancel, broken blocks).
 */
public interface QuantumJobDriver {
    /** Runs {@code jobId} for one tick with {@code opsBudget} operations. */
    TickOutcome tickJob(UUID jobId, long opsBudget, long serverTick);

    /**
     * The core's chunk unloaded (and was saved first): {@code jobId} leaves the grid, the ticker and the
     * waiting mask; nothing is returned or stashed, the re-formed CPU restores it from NBT.
     */
    void detachForUnload(UUID jobId);

    /** Cancels {@code jobId}: what it holds goes back to the network, the rest to the return store. */
    void cancelAndReturn(UUID jobId);

    /**
     * The CPU's blocks are broken: what {@code jobId} holds goes back to the network, drops as AE2 drops,
     * and what cannot drop (beyond AE2's drop limit, non-items, beyond a long) goes to the return store.
     */
    void breakDropAndStash(UUID jobId);

    /** The CPU's saved state changed. */
    void markClusterDirty();

    /**
     * What one job did in a tick.
     *
     * @param pushedOps operations it spent
     * @param stateMutated whether its saved state changed
     * @param finished whether it ended (done, or gone from its runtime)
     * @param remainingTarget how much of its target is left
     * @param assembled accepted assembler executions, excluding unrelated processing
     */
    record TickOutcome(long pushedOps, boolean stateMutated, boolean finished, BigInteger remainingTarget,
            long assembled) {
        public TickOutcome(long pushedOps, boolean stateMutated, boolean finished, BigInteger remainingTarget) {
            this(pushedOps, stateMutated, finished, remainingTarget, 0L);
        }

        public TickOutcome {
            pushedOps = Math.max(0L, pushedOps);
            remainingTarget = remainingTarget == null ? BigInteger.ZERO : remainingTarget;
        }
    }
}
