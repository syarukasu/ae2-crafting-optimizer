package com.syaru.ae2craftingoptimizer.v3.quantum;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * The v3 jobs of one crafting CPU or quantum computer: which run, in which order, what storage they
 * reserve, and how each leaves the CPU. An AE2 CPU runs one job; a quantum computer runs any number,
 * bounded by its storage only, beside Advanced AE's own sub-CPU jobs.
 *
 * <ul>
 *   <li>Each job runs every tick with the CPU's whole budget ({@link CoprocessorAllocator}), as Advanced
 *       AE runs each sub-CPU: no job runs slower because others run beside it.</li>
 *   <li>Each job is asked once per tick. Within its tick the v3 executor runs pass after pass while a
 *       pass makes progress, and a task whose machines were all busy or refused is not tried again in
 *       that tick, so a job that stops early has nothing left to do this tick.</li>
 *   <li>Storage is reserved exactly ({@link ClusterCapacityAccounting}) and released when a job ends.</li>
 *   <li>A chunk unload ({@link #onCoreChunkUnloaded}) only detaches; broken blocks
 *       ({@link #onClusterBroken}) return, drop and stash what the jobs hold.</li>
 * </ul>
 */
public final class QuantumClusterEngine {
    private final int maxConcurrentJobs;
    private final ClusterCapacityAccounting accounting;
    private final ObjectArrayList<UUID> orderedJobIds = new ObjectArrayList<>(4);
    private boolean unloaded;

    /**
     * @param maxConcurrentJobs {@code 1} for an AE2 CPU, {@code Integer.MAX_VALUE} for a quantum computer
     * @param initialPhysicalCapacity the storage the jobs reserve from
     */
    public QuantumClusterEngine(final int maxConcurrentJobs, final BigInteger initialPhysicalCapacity) {
        if (maxConcurrentJobs <= 0) {
            throw new IllegalArgumentException("maxConcurrentJobs must be positive: " + maxConcurrentJobs);
        }
        this.maxConcurrentJobs = maxConcurrentJobs;
        this.accounting = new ClusterCapacityAccounting(initialPhysicalCapacity);
    }

    public ClusterCapacityAccounting accounting() {
        return this.accounting;
    }

    public CapacityView capacityView() {
        return this.accounting.snapshotView();
    }

    public int activeJobCount() {
        return this.orderedJobIds.size();
    }

    /** Whether another job may start (the job limit; storage is checked by {@link #trySubmit}). */
    public boolean hasRoom() {
        return !this.unloaded && this.orderedJobIds.size() < this.maxConcurrentJobs;
    }

    public boolean isUnloaded() {
        return this.unloaded;
    }

    /** Starts {@code reservation}'s job if the job limit and the free storage allow it. */
    public boolean trySubmit(final JobReservation reservation) {
        Objects.requireNonNull(reservation, "reservation");
        if (!hasRoom() || !this.accounting.tryReserve(reservation)) {
            return false;
        }
        this.orderedJobIds.add(reservation.jobId());
        return true;
    }

    /** A job read back from NBT runs again, its reservation restored even beyond the free storage. */
    public void restoreFromNbt(final JobReservation reservation) {
        Objects.requireNonNull(reservation, "reservation");
        this.unloaded = false;
        this.accounting.restoreReservation(reservation);
        if (!this.orderedJobIds.contains(reservation.jobId())) {
            this.orderedJobIds.add(reservation.jobId());
        }
    }

    /**
     * Runs every job once with {@code opsPerJob} operations (the CPU's co-processors + 1, each job's
     * own, as Advanced AE gives each sub-CPU). Returns the operations spent in all.
     */
    public long tickCluster(final long opsPerJob, final long serverTick, final QuantumJobDriver driver) {
        Objects.requireNonNull(driver, "driver");
        if (this.unloaded || this.orderedJobIds.isEmpty() || opsPerJob <= 0L) {
            return 0L;
        }
        long totalPushed = 0L;
        boolean dirty = false;
        for (final UUID jobId : this.orderedJobIds.toArray(new UUID[0])) {
            final QuantumJobDriver.TickOutcome outcome = driver.tickJob(jobId, opsPerJob, serverTick);
            totalPushed += outcome.pushedOps();
            dirty |= settle(jobId, outcome);
        }
        if (dirty) {
            driver.markClusterDirty();
        }
        return totalPushed;
    }

    /** Records one job's tick; whether the CPU's saved state changed. */
    private boolean settle(final UUID jobId, final QuantumJobDriver.TickOutcome outcome) {
        if (outcome.finished()) {
            removeJobInternal(jobId);
            return true;
        }
        this.accounting.updateProgress(jobId, outcome.remainingTarget());
        return outcome.stateMutated() || outcome.pushedOps() > 0L;
    }

    /** Cancels {@code jobId} (GUI, command or API v5) and frees its storage at once. */
    public boolean cancelJob(final UUID jobId, final QuantumJobDriver driver) {
        Objects.requireNonNull(driver, "driver");
        if (!removeJobInternal(jobId)) {
            return false;
        }
        driver.cancelAndReturn(jobId);
        driver.markClusterDirty();
        return true;
    }

    /** The core's chunk unloads: every job is detached, nothing returned or stashed. */
    public void onCoreChunkUnloaded(final QuantumJobDriver driver) {
        Objects.requireNonNull(driver, "driver");
        if (this.unloaded) {
            return;
        }
        this.unloaded = true;
        final UUID[] jobs = this.orderedJobIds.toArray(new UUID[0]);
        this.orderedJobIds.clear();
        this.accounting.clearAll();
        for (final UUID jobId : jobs) {
            driver.detachForUnload(jobId);
        }
    }

    /** The CPU's blocks are broken: every job returns, drops and stashes what it holds. */
    public void onClusterBroken(final QuantumJobDriver driver) {
        Objects.requireNonNull(driver, "driver");
        final UUID[] jobs = this.orderedJobIds.toArray(new UUID[0]);
        this.orderedJobIds.clear();
        this.accounting.clearAll();
        for (final UUID jobId : jobs) {
            driver.breakDropAndStash(jobId);
        }
        if (jobs.length > 0) {
            driver.markClusterDirty();
        }
    }

    /** {@code jobId} ended outside a tick of this engine: it leaves the CPU and frees its storage. */
    public boolean finish(final UUID jobId) {
        return removeJobInternal(jobId);
    }

    /** Forgets every job (the CPU reads its saved state anew, or was taken apart); nothing is called. */
    public void reset() {
        this.orderedJobIds.clear();
        this.accounting.clearAll();
        this.unloaded = false;
    }

    private boolean removeJobInternal(final UUID jobId) {
        final boolean removed = this.orderedJobIds.remove(jobId);
        this.accounting.release(jobId);
        return removed;
    }
}
