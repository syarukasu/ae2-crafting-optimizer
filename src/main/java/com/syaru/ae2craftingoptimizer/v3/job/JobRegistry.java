package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Unified network-scoped registry of all active jobs across AE2 CPUs and Quantum Computers.
 *
 * <p>Stores normal and massive jobs in one flat map so snapshots never drop normal jobs or
 * double-count windows.
 */
public final class JobRegistry {

    private final Map<UUID, UnifiedJob> jobsById;

    /** Creates an empty job registry. */
    public JobRegistry() {
        this.jobsById = new LinkedHashMap<>();
    }

    /**
     * Registers a live job.
     *
     * @param job non-null job
     */
    public void register(final UnifiedJob job) {
        Objects.requireNonNull(job, "job");
        this.jobsById.put(job.meta().jobId(), job);
    }

    /**
     * Looks up an active job by UUID.
     *
     * @param jobId job UUID
     * @return job or {@code null}
     */
    public UnifiedJob get(final UUID jobId) {
        return this.jobsById.get(jobId);
    }

    /**
     * Returns an unmodifiable view of all active jobs.
     *
     * @return active jobs list
     */
    public List<UnifiedJob> activeJobs() {
        return Collections.unmodifiableList(new ArrayList<>(this.jobsById.values()));
    }

    /**
     * Cancels and removes a job atomically in one call.
     *
     * @param jobId target job UUID
     * @param mask network waiting bitmask
     * @param returnSink sink for returned items
     * @return {@code true} if the job existed and was cancelled
     */
    public boolean cancel(
            final UUID jobId,
            final WaitingBitMask mask,
            final InventoryReturnSink returnSink) {
        final UnifiedJob removed = this.jobsById.remove(jobId);
        if (removed == null) {
            return false;
        }
        removed.cancel(mask, returnSink);
        return true;
    }

    /**
     * Removes a finished job: clears its remaining waits and flushes leftovers.
     *
     * @param jobId finished job UUID
     * @param mask network waiting bitmask
     * @param returnSink sink for leftover byproducts
     */
    public void completeAndRemove(final UUID jobId, final WaitingBitMask mask, final InventoryReturnSink returnSink) {
        final UnifiedJob removed = this.jobsById.remove(jobId);
        if (removed != null) {
            removed.release(mask);
            removed.flushCpuInventory(returnSink);
        }
    }

    /**
     * Forgets a job without finishing it (its CPU left this grid); its waits stay registered.
     *
     * @param jobId job UUID
     * @return the removed job or {@code null}
     */
    public UnifiedJob remove(final UUID jobId) {
        return this.jobsById.remove(jobId);
    }

    /**
     * Captures a unified snapshot of all active jobs across the grid.
     *
     * @param currentTick current server game tick
     * @return immutable snapshot list
     */
    public List<AcoJobSnapshot> snapshotGrid(final long currentTick) {
        final List<AcoJobSnapshot> out = new ArrayList<>(this.jobsById.size());
        for (final UnifiedJob job : this.jobsById.values()) {
            out.add(job.toSnapshot(currentTick));
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Captures a unified snapshot of active jobs bound to one CPU or Quantum Computer slot.
     *
     * @param cpuSlotId target CPU / quantum slot ID
     * @param currentTick current server game tick
     * @return immutable snapshot list
     */
    public List<AcoJobSnapshot> snapshotCpu(final int cpuSlotId, final long currentTick) {
        final List<AcoJobSnapshot> out = new ArrayList<>();
        for (final UnifiedJob job : this.jobsById.values()) {
            if (job.meta().cpuSlotId() == cpuSlotId) {
                out.add(job.toSnapshot(currentTick));
            }
        }
        return Collections.unmodifiableList(out);
    }

    public int size() {
        return this.jobsById.size();
    }
}
