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
 *   <li>Each job runs once per tick with the CPU's full budget ({@link CoprocessorAllocator}).</li>
 *   <li>Assembler users take turns leading a tick. Every job may use all the free machine slots.</li>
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
    private UUID[] snapshot;
    private int first;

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
        this.snapshot = null;
        return true;
    }

    /** A job read back from NBT runs again, its reservation restored even beyond the free storage. */
    public void restoreFromNbt(final JobReservation reservation) {
        Objects.requireNonNull(reservation, "reservation");
        this.unloaded = false;
        this.accounting.restoreReservation(reservation);
        if (!this.orderedJobIds.contains(reservation.jobId())) {
            this.orderedJobIds.add(reservation.jobId());
            this.snapshot = null;
        }
    }

    /**
     * Runs every job once with {@code opsPerJob} operations (the CPU's co-processors + 1, each job's
     * own, as Advanced AE gives each sub-CPU). Returns the operations spent in all.
     */
    public long tickCluster(final long opsPerJob, final long serverTick, final QuantumJobDriver driver) {
        Objects.requireNonNull(driver, "driver");
        if (!canRun(opsPerJob)) {
            return 0L;
        }
        long totalPushed = 0L;
        boolean dirty = false;
        final UUID[] order = order();
        int winner = -1;
        long most = 0L;
        int index = this.first;
        for (int visited = 0; visited < order.length; visited++) {
            final int current = index;
            final UUID jobId = order[current];
            index = next(current, order.length);
            if (!registered(order, jobId)) {
                continue;
            }
            final QuantumJobDriver.TickOutcome outcome = driver.tickJob(jobId, opsPerJob, serverTick);
            if (outcome.assembled() > most) {
                most = outcome.assembled();
                winner = current;
            }
            totalPushed += outcome.pushedOps();
            dirty |= settle(jobId, outcome);
        }
        rotate(order, winner);
        if (dirty) {
            driver.markClusterDirty();
        }
        return totalPushed;
    }

    private boolean canRun(long opsPerJob) {
        return !this.unloaded && !this.orderedJobIds.isEmpty() && opsPerJob > 0L;
    }

    private boolean registered(UUID[] order, UUID jobId) {
        return order == this.snapshot || this.accounting.reservation(jobId) != null;
    }

    /** Reuse the immutable turn order until the cluster's membership changes, even inside a callback. */
    private UUID[] order() {
        if (this.snapshot == null) {
            this.snapshot = this.orderedJobIds.toArray(new UUID[0]);
        }
        return this.snapshot;
    }

    private static int next(int index, int size) {
        return index + 1 == size ? 0 : index + 1;
    }

    /**
     * Start after the heaviest actual assembler user. A partial handover followed by another
     * job filling all leftover slots should not let that second job lead again next tick.
     * Nothing is split or held back. All providers still take whatever they can now.
     */
    private void rotate(UUID[] order, int winner) {
        if (winner < 0 || this.orderedJobIds.size() < 2) {
            return;
        }
        int successor = next(winner, order.length);
        this.first = order == this.snapshot ? successor : survivingSuccessor(order, successor);
    }

    private int survivingSuccessor(UUID[] order, int index) {
        int position = index;
        for (int i = 0; i < order.length; i++) {
            if (this.accounting.reservation(order[position]) != null) {
                return this.orderedJobIds.indexOf(order[position]);
            }
            position = next(position, order.length);
        }
        return 0;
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
        final UUID[] jobs = order();
        clearOrder();
        this.accounting.clearAll();
        for (final UUID jobId : jobs) {
            driver.detachForUnload(jobId);
        }
    }

    /** The CPU's blocks are broken: every job returns, drops and stashes what it holds. */
    public void onClusterBroken(final QuantumJobDriver driver) {
        Objects.requireNonNull(driver, "driver");
        final UUID[] jobs = order();
        clearOrder();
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
        clearOrder();
        this.accounting.clearAll();
        this.unloaded = false;
    }

    private void clearOrder() {
        this.orderedJobIds.clear();
        this.snapshot = null;
        this.first = 0;
    }

    private boolean removeJobInternal(final UUID jobId) {
        final int index = this.orderedJobIds.indexOf(jobId);
        if (index >= 0) {
            this.orderedJobIds.remove(index);
            this.snapshot = null;
            if (index < this.first) {
                this.first--;
            }
            if (this.first >= this.orderedJobIds.size()) {
                this.first = 0;
            }
        }
        this.accounting.release(jobId);
        return index >= 0;
    }
}
