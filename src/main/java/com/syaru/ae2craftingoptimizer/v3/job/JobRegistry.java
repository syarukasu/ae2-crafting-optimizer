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

    private final Map<UUID, AwaitingJobs.Seat> jobsById;
    private final AwaitingJobs awaiting = new AwaitingJobs();
    /** Stable insertion order across reentrant deliveries. Only membership changes copy the rows. */
    private List<UnifiedJob> active = List.of();
    /** Counts membership changes, so that a walk over an older {@link #activeJobs} can tell. */
    private int epoch;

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
        final AwaitingJobs.Seat before = this.jobsById.get(job.meta().jobId());
        if (before != null && before.job() == job) {
            return;
        }
        if (before != null) {
            this.awaiting.leave(before);
        }
        this.jobsById.put(job.meta().jobId(), this.awaiting.join(job, before));
        changed();
    }

    /** The registered jobs by the keys they await. */
    public AwaitingJobs awaiting() {
        return this.awaiting;
    }

    /**
     * Membership changes since the registry was made; equal values mean {@link #activeJobs} is the
     * same list.
     *
     * @return the current membership epoch
     */
    public int epoch() {
        return this.epoch;
    }

    /**
     * Whether {@code job} is still registered here (not cancelled, completed, moved or replaced).
     *
     * @param job a job from an earlier {@link #activeJobs}
     * @return {@code true} while it is the registered job of its id
     */
    public boolean holds(final UnifiedJob job) {
        return get(job.meta().jobId()) == job;
    }

    private void changed() {
        final List<UnifiedJob> rows = new ArrayList<>(this.jobsById.size());
        for (final AwaitingJobs.Seat seat : this.jobsById.values()) {
            rows.add(seat.job());
        }
        this.active = List.copyOf(rows);
        this.epoch++;
    }

    /**
     * Looks up an active job by UUID.
     *
     * @param jobId job UUID
     * @return job or {@code null}
     */
    public UnifiedJob get(final UUID jobId) {
        final AwaitingJobs.Seat seat = this.jobsById.get(jobId);
        return seat == null ? null : seat.job();
    }

    /**
     * Returns the active jobs in registration order: one immutable list per membership, which a caller
     * may keep walking while jobs come and go.
     *
     * @return active jobs list
     */
    public List<UnifiedJob> activeJobs() {
        return this.active;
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
        final UnifiedJob removed = remove(jobId);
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
        final UnifiedJob removed = remove(jobId);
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
        final AwaitingJobs.Seat removed = this.jobsById.remove(jobId);
        if (removed == null) {
            return null;
        }
        this.awaiting.leave(removed);
        changed();
        return removed.job();
    }

    /**
     * Captures a unified snapshot of all active jobs across the grid.
     *
     * @param currentTick current server game tick
     * @return immutable snapshot list
     */
    public List<AcoJobSnapshot> snapshotGrid(final long currentTick) {
        final List<AcoJobSnapshot> out = new ArrayList<>(this.jobsById.size());
        for (final UnifiedJob job : this.active) {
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
        for (final UnifiedJob job : this.active) {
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
