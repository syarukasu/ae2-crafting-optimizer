package com.syaru.ae2craftingoptimizer.v3.runtime;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.job.InventoryReturnSink;
import com.syaru.ae2craftingoptimizer.v3.job.JobRegistry;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.ledger.FlatNetworkLedger;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Single per-grid runtime facade tying M1 ({@link KeyIndex}), M2 ({@link WaitingBitMask}),
 * M3 ({@link FlatNetworkLedger}), M4 ({@link JobRegistry}), and M5 ({@link BatchExecutor}) together.
 *
 * <p>The key index and waiting mask may be shared by every grid of a server (the Forge layer does so),
 * which keeps a job's tables valid when its CPU moves to another grid.</p>
 *
 * @param <K> external key type ({@code appeng.api.stacks.AEKey} in Forge layer)
 */
public final class GridRuntime<K> {
    private final KeyIndex<K> keyIndex;
    private final WaitingBitMask waitingMask;
    private final FlatNetworkLedger ledger;
    private final JobRegistry jobs;
    private final BatchExecutor executor;

    /**
     * Constructs a self-contained runtime with its own key index and waiting mask.
     *
     * @param catalog grid pattern catalog
     */
    public GridRuntime(final PatternCatalog catalog) {
        this(catalog, new KeyIndex<>(), new WaitingBitMask());
    }

    /**
     * Constructs a runtime over a shared key index and waiting mask.
     *
     * @param catalog grid pattern catalog
     * @param keyIndex key index shared with the jobs' tables
     * @param waitingMask waiting mask consulted by {@code insertIntoCpus}
     */
    public GridRuntime(final PatternCatalog catalog, final KeyIndex<K> keyIndex, final WaitingBitMask waitingMask) {
        this.keyIndex = Objects.requireNonNull(keyIndex, "keyIndex");
        this.waitingMask = Objects.requireNonNull(waitingMask, "waitingMask");
        this.ledger = new FlatNetworkLedger();
        this.jobs = new JobRegistry();
        this.executor = new BatchExecutor(catalog);
    }

    public KeyIndex<K> keyIndex() {
        return this.keyIndex;
    }

    public WaitingBitMask waitingMask() {
        return this.waitingMask;
    }

    public FlatNetworkLedger ledger() {
        return this.ledger;
    }

    public JobRegistry jobs() {
        return this.jobs;
    }

    public BatchExecutor executor() {
        return this.executor;
    }

    /** Submits a completed {@link UnifiedPlan} directly into the registry without window slicing. */
    public UnifiedJob submitDirect(final int cpuSlotId, final UnifiedPlan plan, final long currentTick) {
        return submitDirect(UUID.randomUUID(), cpuSlotId, plan, currentTick);
    }

    /** Submits a completed {@link UnifiedPlan} as the job {@code jobId} (a standard craft's crafting id). */
    public UnifiedJob submitDirect(final UUID jobId, final int cpuSlotId, final UnifiedPlan plan,
            final long currentTick) {
        final UnifiedJob job = new UnifiedJob(jobId, cpuSlotId, plan, currentTick);
        this.jobs.register(job);
        return job;
    }

    /** Adds a restored or moved job whose waits are already registered with the shared mask. */
    public void adopt(final UnifiedJob job) {
        this.jobs.register(job);
    }

    /**
     * Entry point for {@code CraftingService.insertIntoCpus}: an O(1) bitset test, then the jobs.
     *
     * @param key inserted key
     * @param amount positive inserted amount
     * @param simulate {@code true} for {@code Actionable.SIMULATE}: nothing changes
     * @return amount the jobs' CPUs hold (awaited final outputs continue into storage, as in AE2)
     */
    public BigInteger routeInsertIntoJobs(final K key, final BigInteger amount, final boolean simulate) {
        Objects.requireNonNull(amount, "amount");
        final int keyId = this.keyIndex.lookup(key);
        if (amount.signum() <= 0 || this.jobs.size() == 0 || !this.waitingMask.isWaited(keyId)) {
            return BigInteger.ZERO;
        }
        BigInteger remaining = amount;
        for (final UnifiedJob job : this.jobs.activeJobs()) {
            remaining = remaining.subtract(offer(job, keyId, remaining, simulate));
        }
        return amount.subtract(remaining);
    }

    /**
     * {@link #routeInsertIntoJobs} for an amount within a long, as {@code insertIntoCpus} passes it: no
     * {@link BigInteger} for a key no job awaits, nor for an intermediate a job awaits (only the final
     * output goes through its requester's BigInteger delivery).
     */
    public long routeInsertLong(final K key, final long amount, final boolean simulate) {
        final int keyId = this.keyIndex.lookup(key);
        if (amount <= 0L || this.jobs.size() == 0 || !this.waitingMask.isWaited(keyId)) {
            return 0L;
        }
        long remaining = amount;
        for (final UnifiedJob job : this.jobs.activeJobs()) {
            remaining -= offerLong(job, keyId, remaining, simulate);
        }
        return amount - remaining;
    }

    private long offerLong(final UnifiedJob job, final int keyId, final long amount, final boolean simulate) {
        if (amount <= 0L) {
            return 0L;
        }
        return simulate ? job.acceptableLong(keyId, amount) : job.acceptInsertedLong(keyId, amount, this.waitingMask);
    }

    private BigInteger offer(final UnifiedJob job, final int keyId, final BigInteger amount, final boolean simulate) {
        if (amount.signum() <= 0) {
            return BigInteger.ZERO;
        }
        return simulate ? job.acceptable(keyId, amount) : job.acceptInserted(keyId, amount, this.waitingMask);
    }

    /** Executes one server tick for a single job and cleans it up automatically on completion. */
    public long tickJob(final UUID jobId, final long opsBudget, final BatchSink sink,
            final InventoryReturnSink returnSink) {
        final UnifiedJob job = this.jobs.get(jobId);
        if (job == null) {
            return 0L;
        }
        final long pushed = job.isFinished() ? 0L : this.executor.executeTick(job, opsBudget, sink, this.waitingMask);
        if (job.isFinished()) {
            this.jobs.completeAndRemove(jobId, this.waitingMask, returnSink);
        }
        return pushed;
    }

    public List<AcoJobSnapshot> snapshotGrid(final long currentTick) {
        return this.jobs.snapshotGrid(currentTick);
    }

    public List<AcoJobSnapshot> snapshotCpu(final int cpuSlotId, final long currentTick) {
        return this.jobs.snapshotCpu(cpuSlotId, currentTick);
    }

    public boolean cancel(final UUID jobId, final InventoryReturnSink returnSink) {
        return this.jobs.cancel(jobId, this.waitingMask, returnSink);
    }
}
