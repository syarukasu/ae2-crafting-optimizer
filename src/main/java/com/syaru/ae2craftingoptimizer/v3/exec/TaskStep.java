package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.BigCounts;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.math.BigInteger;
import java.util.List;

/** One job's tick inside {@link BatchExecutor}: passes over its tasks and the pushes of each task. */
final class TaskStep {
    /** {@link #step} result of a task that waits for materials. */
    private static final long WAITING = -1L;

    private final BatchExecutor owner;
    private final UnifiedJob job;
    private final BatchSink sink;
    private final WaitingBitMask mask;
    /** The tasks the passes still visit: see {@link ActiveTasks}. */
    private final ActiveTasks active;

    TaskStep(final BatchExecutor owner, final UnifiedJob job, final BatchSink sink, final WaitingBitMask mask) {
        this.owner = owner;
        this.job = job;
        this.sink = sink;
        this.mask = mask;
        this.active = new ActiveTasks(job.tasks().size());
    }

    /**
     * One pass over the tasks still active in this tick ({@link ActiveTasks}); returns the executions
     * pushed. The first pass visits every task; a later pass only those that pushed in the pass before
     * and the waiting ones supplied in it. A task that pushes nothing leaves the list in the same pass,
     * so a full task costs nothing in the passes after it, however large the operation budget.
     */
    long runPass(final long remainingOps) {
        final List<TaskState> tasks = this.job.tasks();
        this.active.beginPass(this.job.cpuInventory(), this.sink);
        long executed = 0L;
        for (int index = this.active.nextTask(); index >= 0 && executed < remainingOps;
                index = this.active.nextTask()) {
            final TaskState task = tasks.get(index);
            if (!task.isDone()) {
                executed += settle(index, task, step(task, remainingOps - executed));
            }
        }
        return executed;
    }

    /** Keeps a task that pushed in the next pass, parks a waiting one; returns the executions pushed. */
    private long settle(final int index, final TaskState task, final long pushed) {
        if (pushed > 0L) {
            this.active.progressed(index);
            return pushed;
        }
        if (pushed == WAITING) {
            this.active.park(index, task.blockerKeyId(), this.sink);
        }
        return 0L;
    }

    /** How many task visits this tick made over all its passes. */
    long visits() {
        return this.active.visits();
    }

    /** Executions the task pushed, 0 when it is full for the tick, or {@link #WAITING}. */
    private long step(final TaskState task, final long remainingOps) {
        if (stillBlocked(task)) {
            countDiag(BatchExecDiag.Counter.VERSION_SKIP, 0L);
            return WAITING;
        }
        final FlatPattern pattern = this.owner.catalog().patternById(task.patternId());
        final List<ProviderBinding> providers = pattern == null ? List.of() : this.sink.providersFor(task.patternId());
        if (providers.isEmpty()) {
            return 0L;
        }
        final long bound = bound(task, pattern, providers.size(), remainingOps);
        final long pushed = bound <= 0L ? bound : dispatch(task, pattern, providers, bound);
        this.sink.releaseSlowInputs();
        return pushed;
    }

    /**
     * How many executions the task's inputs and the network's energy allow, at most {@code remainingOps};
     * short of inputs the task waits for them ({@link #WAITING}; the provider cycle moves on as AE2's
     * would).
     */
    private long bound(final TaskState task, final FlatPattern pattern, final int providers,
            final long remainingOps) {
        final long maxByStock = stocked(task, pattern, remainingOps);
        if (maxByStock <= 0L) {
            markBlocked(task, pattern);
            task.advanceCursor(1L, providers);
            return WAITING;
        }
        task.clearBlockedVersion();
        return this.sink.boundByEnergy(pattern, maxByStock);
    }

    /**
     * Whether a task waiting for materials can be skipped in O(1): nothing it waits on moved. Waiting on
     * one key, that key's versions in the job's inventory and in the network storage; otherwise both
     * whole versions.
     */
    private boolean stillBlocked(final TaskState task) {
        final int key = task.blockerKeyId();
        final BigCountTable inventory = this.job.cpuInventory();
        return key < 0 ? task.isBlockedAt(inventory.version(), this.sink.networkVersion())
                : task.isBlockedAt(inventory.keyVersion(key), this.sink.networkKeyVersion(key));
    }

    /**
     * The task waits for materials. With exact single-key slots it waits on the first input the job's
     * inventory lacks (its blocker), so traffic of other keys never wakes it; with alternatives or fuzzy
     * slots, or no input found lacking, it waits on the whole inventory and storage.
     */
    private void markBlocked(final TaskState task, final FlatPattern pattern) {
        final BigCountTable inventory = this.job.cpuInventory();
        final int key = pattern.exactInputs() ? blocker(pattern, inventory) : -1;
        if (key < 0) {
            task.markBlockedAtVersions(inventory.version(), this.sink.networkVersion());
        } else {
            task.markBlockedOn(key, inventory.keyVersion(key), this.sink.networkKeyVersion(key));
        }
    }

    private static int blocker(final FlatPattern pattern, final BigCountTable inventory) {
        for (int i = 0; i < pattern.inputCount(); i++) {
            if (!inventory.hasAtLeastLong(pattern.inputKeyId(i), pattern.inputPerExec(i))) {
                return pattern.inputKeyId(i);
            }
        }
        return -1;
    }

    /**
     * The executions the job's inventory covers now; below what this tick could push, inputs for a
     * few ticks of work ({@link AcoFlags#DRAW_TICKS}) are drawn from the network first.
     */
    private long stocked(final TaskState task, final FlatPattern pattern, final long remainingOps) {
        final long bound = inventoryBound(task, pattern, remainingOps);
        final long cap = AmountMath.minBigAndLong(task.remainingExecutions(), remainingOps);
        if (bound >= cap) {
            return bound;
        }
        final long window = AmountMath.minBigAndLong(task.remainingExecutions(),
                AmountMath.saturatingMultiply(remainingOps, AcoFlags.DRAW_TICKS));
        return this.sink.drawInputs(pattern, window) ? inventoryBound(task, pattern, remainingOps) : bound;
    }

    private long inventoryBound(final TaskState task, final FlatPattern pattern, final long remainingOps) {
        final long cap = AmountMath.minBigAndLong(task.remainingExecutions(), remainingOps);
        if (pattern.lane() == DispatchLane.SLOW_AE2) {
            return this.sink.slowInputsReady(pattern) ? cap : 0L;
        }
        final BigCountTable inventory = this.job.cpuInventory();
        long bound = cap;
        for (int i = 0; i < pattern.inputCount() && bound > 0L; i++) {
            bound = BigCounts.boundBatchMultiplier(inventory, pattern.inputKeyId(i), pattern.inputPerExec(i), bound);
        }
        return bound;
    }

    private long dispatch(final TaskState task, final FlatPattern pattern, final List<ProviderBinding> providers,
            final long maxAllowed) {
        final int count = providers.size();
        final int start = task.roundRobinCursor() % count;
        long executed = 0L;
        for (int offset = 0; offset < count && executed < maxAllowed; offset++) {
            final long pushed = tryProvider(providers.get((start + offset) % count), pattern, maxAllowed - executed);
            if (pushed > 0L) {
                executed += pushed;
                task.decrementByLong(pushed);
                task.advanceCursor(offset + 1L, count);
                if (task.isDone()) {
                    break;
                }
            }
        }
        return executed;
    }

    /**
     * Pushes through one provider. A busy provider is skipped as a whole for the rest of the tick; a
     * refusal skips only this (provider, pattern) pair, so the provider's other patterns are still
     * asked. Returns the executions pushed, 0 on refusal, or -1 when skipped.
     */
    private long tryProvider(final ProviderBinding binding, final FlatPattern pattern, final long maxBatch) {
        final TickGuardState guard = this.owner.guard();
        final long pair = binding.pairKey(pattern.patternId());
        if (guard.isRejected(binding.busyKey()) || guard.isRejected(pair)) {
            countDiag(BatchExecDiag.Counter.NEGATIVE_SKIP, 0L);
            return -1L;
        }
        if (this.sink.providerBusy(binding)) {
            guard.markRejected(binding.busyKey());
            countDiag(BatchExecDiag.Counter.NEGATIVE_SKIP, 0L);
            return -1L;
        }
        final long pushed = fastLane(binding, pattern) ? pushFast(binding, pattern, maxBatch) : pushSlow(binding, pattern);
        if (pushed <= 0L) {
            guard.markRejected(pair);
        }
        return pushed;
    }

    private static boolean fastLane(final ProviderBinding binding, final FlatPattern pattern) {
        return AcoFlags.ENABLE_BATCH_EXEC
                && pattern.lane() == DispatchLane.FAST_BATCH
                && binding.fastBatchCapable()
                && !binding.overloadPending();
    }

    private long pushFast(final ProviderBinding binding, final FlatPattern pattern, final long maxBatch) {
        final long accepted = this.sink.queryFastCapacity(binding, pattern, maxBatch);
        if (accepted <= 0L || !this.sink.pushFastBatch(binding, pattern, accepted)) {
            return 0L;
        }
        commitFast(pattern, accepted);
        countDiag(BatchExecDiag.Counter.FAST_BATCH, accepted);
        return accepted;
    }

    private long pushSlow(final ProviderBinding binding, final FlatPattern pattern) {
        countDiag(BatchExecDiag.Counter.SLOW_PATH, 0L);
        return this.sink.pushSlowSingle(binding, pattern) ? 1L : 0L;
    }

    /** Books a fast push: inputs leave the CPU inventory, energy is charged, outputs are awaited. */
    private void commitFast(final FlatPattern pattern, final long batchCount) {
        final BigCountTable inventory = this.job.cpuInventory();
        final BigInteger batch = BigInteger.valueOf(batchCount);
        for (int i = 0; i < pattern.inputCount(); i++) {
            inventory.trySubBig(pattern.inputKeyId(i), BigInteger.valueOf(pattern.inputPerExec(i)).multiply(batch));
        }
        this.sink.consumeEnergy(pattern, batchCount);
        for (int i = 0; i < pattern.outputCount(); i++) {
            final BigInteger expected = BigInteger.valueOf(pattern.outputPerExec(i)).multiply(batch);
            this.job.expectOutput(pattern.outputKeyId(i), expected, this.mask);
        }
    }

    private void countDiag(final BatchExecDiag.Counter counter, final long batch) {
        BatchExecDiag.count(this.owner.diagOrNull(), counter, batch);
    }
}
