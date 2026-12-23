package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PlannedTask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.IntPredicate;

/**
 * Single-entity {@code BigInteger}-native crafting job (M4-B).
 *
 * <p>Used identically for small 10-item orders and {@code 10^1024} orders, on both standard AE2 CPUs
 * and AdvancedAE Quantum Computers. No parent/child window splitting exists, eliminating double
 * counting, orphan sub-jobs, and cancel leaks by construction.</p>
 *
 * <p>Insertions follow AE2's {@code CraftingCpuLogic.insert}: only awaited keys are taken; an awaited
 * final output counts towards the target but is not held by the CPU (it continues into network
 * storage); the job is done once the whole target has arrived.</p>
 */
public final class UnifiedJob {
    /** {@link #awaited}: the job awaits nothing the arrival counts for. */
    public static final int NOT_AWAITED = -1;

    private final JobMeta meta;
    private final BigCountTable cpuInventory;
    private final BigCountTable waitingFor;
    private final List<TaskState> tasks;
    private boolean cancelled;
    private TargetSink targetSink = TargetSink.NONE;

    /** A live job of a completed {@code plan} on CPU slot {@code cpuSlotId}, submitted at {@code currentTick}. */
    public UnifiedJob(final UUID jobId, final int cpuSlotId, final UnifiedPlan plan, final long currentTick) {
        this(new JobMeta(jobId, cpuSlotId, plan.header(), currentTick), tasksOf(plan));
        final BigCountTable extracted = plan.extractedFromNetwork();
        extracted.forEachNonZero(id -> this.cpuInventory.setExact(id, extracted.getBig(id)));
    }

    /**
     * Restores a job from saved parts; its inventory and awaited outputs are filled in by the caller
     * ({@link #cpuInventory()}, {@link #restoreWaiting}) and its waits registered with {@link #attach}.
     */
    public UnifiedJob(final JobMeta meta, final List<TaskState> tasks) {
        this.meta = Objects.requireNonNull(meta, "meta");
        this.cpuInventory = new BigCountTable();
        this.waitingFor = new BigCountTable();
        this.tasks = List.copyOf(tasks);
    }

    private static List<TaskState> tasksOf(final UnifiedPlan plan) {
        if (!plan.isComplete()) {
            throw new IllegalArgumentException("Cannot submit incomplete plan");
        }
        final List<TaskState> states = new ArrayList<>(plan.tasks().size());
        final TaskRows rows = new TaskRows(plan.tasks().size());
        for (final PlannedTask planned : plan.tasks()) {
            states.add(rows.add(planned.patternId(), planned.executions(), planned.takes()));
        }
        return states;
    }

    public JobMeta meta() {
        return this.meta;
    }

    public BigCountTable cpuInventory() {
        return this.cpuInventory;
    }

    public BigCountTable waitingFor() {
        return this.waitingFor;
    }

    public List<TaskState> tasks() {
        return this.tasks;
    }

    public boolean isCancelled() {
        return this.cancelled;
    }

    /** Arrivals of the final output go to {@code sink} (the job's requester), as AE2's crafting link. */
    public void deliverTargetTo(final TargetSink sink) {
        this.targetSink = Objects.requireNonNull(sink, "sink");
    }

    /** Registers an expected output arrival from a pushed batch and keeps {@link WaitingBitMask} in step. */
    public void expectOutput(final int keyId, final BigInteger amount, final WaitingBitMask mask) {
        Objects.requireNonNull(mask, "mask");
        AmountMath.requirePositiveWithinLimit(amount, "amount");
        final boolean wasZero = this.waitingFor.isZero(keyId);
        this.waitingFor.addBig(keyId, amount);
        if (wasZero) {
            mask.registerWait(keyId);
        }
    }

    /** {@link #expectOutput} of an amount within a long ({@code 0} expects nothing): no allocation. */
    public void expectOutputLong(final int keyId, final long amount, final WaitingBitMask mask) {
        Objects.requireNonNull(mask, "mask");
        if (amount <= 0L) {
            return;
        }
        final boolean wasZero = this.waitingFor.isZero(keyId);
        this.waitingFor.addLong(keyId, amount);
        if (wasZero) {
            mask.registerWait(keyId);
        }
    }

    /** Restores an awaited amount without touching any mask (see {@link #attach}). */
    public void restoreWaiting(final int keyId, final BigInteger amount) {
        this.waitingFor.addBig(keyId, amount);
    }

    /** Registers every awaited key with {@code mask} (restored or moved job). */
    public void attach(final WaitingBitMask mask) {
        this.waitingFor.forEachNonZero(mask::registerWait);
    }

    /** Unregisters every awaited key from {@code mask} without forgetting it. */
    public void detach(final WaitingBitMask mask) {
        this.waitingFor.forEachNonZero(mask::unregisterWait);
    }

    /**
     * How much of {@code incomingAmount} an insertion would hand to this job ({@code SIMULATE}).
     *
     * @param keyId dense key ID arriving
     * @param incomingAmount positive inserted quantity
     * @return amount the CPU would hold, or for the final output what its requester would take
     */
    public BigInteger acceptable(final int keyId, final BigInteger incomingAmount) {
        return acceptableAs(keyId, keyId, incomingAmount);
    }

    /** {@link #acceptable} of {@code arrivedId}, standing for the awaited {@code keyId} ({@link #awaited}). */
    public BigInteger acceptableAs(final int keyId, final int arrivedId, final BigInteger incomingAmount) {
        if (this.cancelled) {
            return BigInteger.ZERO;
        }
        final BigInteger awaited = this.waitingFor.getBig(keyId).min(incomingAmount);
        if (keyId != this.meta.targetKeyId()) {
            return awaited;
        }
        return awaited.signum() > 0 ? this.targetSink.deliver(arrivedId, awaited, true) : BigInteger.ZERO;
    }

    /**
     * The awaited key an arrival of {@code arrivedId} counts for: itself, else the first one it {@code stands} for, else
     * {@link #NOT_AWAITED}.
     */
    public int awaited(final int arrivedId, final IntPredicate stands) {
        if (this.cancelled || !this.waitingFor.isZero(arrivedId)) {
            return this.cancelled ? NOT_AWAITED : arrivedId;
        }
        final int[] found = {NOT_AWAITED};
        this.waitingFor.forEachNonZero(id -> found[0] = found[0] == NOT_AWAITED && stands.test(id) ? id : found[0]);
        return found[0];
    }

    /**
     * Accepts an inserted stack if this job waits for it ({@code MODULATE}).
     *
     * @param keyId dense key ID arriving
     * @param incomingAmount positive inserted quantity
     * @param mask network-wide waiting bitmask
     * @return amount now held by the CPU; an awaited final output counts as delivered and returns what
     *         its requester took ({@link TargetSink}), the rest continuing into storage
     */
    public BigInteger acceptInserted(final int keyId, final BigInteger incomingAmount, final WaitingBitMask mask) {
        return acceptInsertedAs(keyId, keyId, incomingAmount, mask);
    }

    /** {@link #acceptInserted} of {@code arrivedId}, standing for the awaited {@code keyId}: the CPU holds what arrived. */
    public BigInteger acceptInsertedAs(final int keyId, final int arrivedId, final BigInteger incomingAmount,
            final WaitingBitMask mask) {
        Objects.requireNonNull(mask, "mask");
        if (this.cancelled || incomingAmount.signum() <= 0 || this.waitingFor.isZero(keyId)) {
            return BigInteger.ZERO;
        }
        final BigInteger accepted = this.waitingFor.subtractUpToBig(keyId, incomingAmount);
        if (this.waitingFor.isZero(keyId)) {
            mask.unregisterWait(keyId);
        }
        if (keyId == this.meta.targetKeyId()) {
            this.meta.addCompleted(accepted);
            return this.targetSink.deliver(arrivedId, accepted, false);
        }
        this.cpuInventory.addBig(arrivedId, accepted);
        return accepted;
    }

    /**
     * {@link #acceptable} within a long. An intermediate is answered from the awaited count alone; only
     * the final output asks its requester, as a {@link BigInteger}.
     */
    public long acceptableLong(final int keyId, final long incomingAmount) {
        if (this.cancelled || keyId == this.meta.targetKeyId()) {
            return this.cancelled ? 0L : acceptable(keyId, BigInteger.valueOf(incomingAmount)).longValue();
        }
        return Math.min(this.waitingFor.getLongClamped(keyId), incomingAmount);
    }

    /**
     * {@link #acceptInserted} within a long: an awaited intermediate goes straight into the CPU's
     * inventory, a supply that wakes the tasks waiting on that key alone.
     */
    public long acceptInsertedLong(final int keyId, final long incomingAmount, final WaitingBitMask mask) {
        if (keyId == this.meta.targetKeyId()) {
            return acceptInserted(keyId, BigInteger.valueOf(incomingAmount), mask).longValue();
        }
        if (this.cancelled || incomingAmount <= 0L || this.waitingFor.isZero(keyId)) {
            return 0L;
        }
        final long accepted = this.waitingFor.subtractUpToLong(keyId, incomingAmount);
        if (this.waitingFor.isZero(keyId)) {
            mask.unregisterWait(keyId);
        }
        this.cpuInventory.addLong(keyId, accepted);
        return accepted;
    }

    /** Done once cancelled, once the whole target arrived (as AE2), or with nothing left to do or await. */
    public boolean isFinished() {
        return this.cancelled || this.meta.remainingTarget().signum() == 0
                || this.waitingFor.nonZeroCount() == 0 && allTasksDone();
    }

    private boolean allTasksDone() {
        for (final TaskState task : this.tasks) {
            if (!task.isDone()) {
                return false;
            }
        }
        return true;
    }

    /** Cancels this job: clears its waits and returns all CPU-held items. */
    public void cancel(final WaitingBitMask mask, final InventoryReturnSink returnSink) {
        Objects.requireNonNull(returnSink, "returnSink");
        if (this.cancelled) {
            return;
        }
        this.cancelled = true;
        release(mask);
        flushCpuInventory(returnSink);
    }

    /** Clears every remaining wait (finish or cancel). */
    public void release(final WaitingBitMask mask) {
        Objects.requireNonNull(mask, "mask");
        detach(mask);
        this.waitingFor.clearAll();
    }

    /** Returns the CPU inventory: each key leaves by what the sink took at once, the refused rest stays held. */
    public void flushCpuInventory(final InventoryReturnSink returnSink) {
        Objects.requireNonNull(returnSink, "returnSink");
        this.cpuInventory.forEachNonZero(id -> {
            final BigInteger held = this.cpuInventory.getBig(id);
            final BigInteger accepted = returnSink.returnToNetwork(id, held);
            this.cpuInventory.subtractUpToBig(id, accepted == null ? BigInteger.ZERO : accepted.max(BigInteger.ZERO).min(held));
        });
    }

    /** Builds an immutable snapshot for AQE / InsaneAE / UI display with no dual-counting. */
    public AcoJobSnapshot toSnapshot(final long currentTick) {
        return this.meta.snapshot(currentTick);
    }
}
