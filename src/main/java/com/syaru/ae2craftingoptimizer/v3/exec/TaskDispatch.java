package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.math.BigInteger;
import java.util.List;

/**
 * The pushes of one task's step ({@link TaskStep}). Its providers are asked from the one that took its
 * last push, each for all the step may still push, so one provider that takes the batch is one call. A
 * provider that, asked again, takes nothing more is full for the pattern: the (provider, pattern) pair
 * is skipped for the rest of the tick, a busy provider (items in its send list) as a whole. When the providers together took
 * less than the step allowed, every one of them is full: the step is {@link #saturated}, and the task
 * stays out of the tick's later passes.
 */
final class TaskDispatch {
    private final BatchExecutor owner;
    private final UnifiedJob job;
    private final BatchSink sink;
    private final WaitingBitMask mask;
    private boolean saturated;

    TaskDispatch(final BatchExecutor owner, final UnifiedJob job, final BatchSink sink, final WaitingBitMask mask) {
        this.owner = owner;
        this.job = job;
        this.sink = sink;
        this.mask = mask;
    }

    /** Whether the last {@link #dispatch} found every provider full before pushing all it allowed. */
    boolean saturated() {
        return this.saturated;
    }

    /** Pushes up to {@code maxAllowed} executions of the task; returns the executions pushed. */
    long dispatch(final TaskState task, final FlatPattern pattern, final List<ProviderBinding> providers,
            final long maxAllowed) {
        final int count = providers.size();
        final int start = task.roundRobinCursor() % count;
        long executed = 0L;
        int last = 0;
        for (int offset = 0; offset < count && executed < maxAllowed; offset++) {
            final long pushed = tryProvider(task, providers.get((start + offset) % count), pattern,
                    maxAllowed - executed);
            if (pushed > 0L) {
                executed += pushed;
                last = offset;
            }
        }
        task.advanceCursor(last, count);
        this.saturated = executed < maxAllowed;
        return executed;
    }

    /**
     * Pushes through one provider, asking again while it takes some but not all (a target may take a
     * batch per call). Returns the executions pushed, or -1 when the provider or the pair is skipped for
     * the tick; a provider that ends taking nothing more is skipped from now on for the pattern. Each push
     * leaves the task at once.
     */
    private long tryProvider(final TaskState task, final ProviderBinding binding, final FlatPattern pattern,
            final long maxBatch) {
        final long pair = binding.pairKey(pattern.patternId());
        if (skipped(binding, pair)) {
            countDiag(BatchExecDiag.Counter.NEGATIVE_SKIP, 0L);
            return -1L;
        }
        long pushed = 0L;
        long got;
        do {
            got = pushOnce(task, binding, pattern, maxBatch - pushed);
            pushed += got;
        } while (got > 0L && pushed < maxBatch);
        if (pushed < maxBatch) {
            this.owner.guard().markRejected(pair);
        }
        return pushed;
    }

    /** Whether the provider or the pair is skipped for the tick; a busy provider is skipped from now on. */
    private boolean skipped(final ProviderBinding binding, final long pair) {
        final TickGuardState guard = this.owner.guard();
        if (guard.isRejected(binding.busyKey()) || guard.isRejected(pair)) {
            return true;
        }
        if (this.sink.providerBusy(binding)) {
            guard.markRejected(binding.busyKey());
            return true;
        }
        return false;
    }

    private long pushOnce(final TaskState task, final ProviderBinding binding, final FlatPattern pattern,
            final long maxBatch) {
        final long pushed = fastLane(binding, pattern) ? pushFast(binding, pattern, maxBatch)
                : pushSlow(task, binding, pattern, maxBatch);
        task.decrementByLong(pushed);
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

    /** A slow push; should the provider throw, what it took first still leaves the task, as the sink booked it. */
    private long pushSlow(final TaskState task, final ProviderBinding binding, final FlatPattern pattern,
            final long maxBatch) {
        countDiag(BatchExecDiag.Counter.SLOW_PATH, 0L);
        boolean returned = false;
        try {
            final long pushed = this.sink.pushSlowBatch(binding, pattern, maxBatch);
            returned = true;
            return pushed;
        } finally {
            if (!returned) {
                task.decrementByLong(this.sink.slowPushedSoFar());
            }
        }
    }

    /** Books a fast push: inputs leave the CPU inventory, energy is charged, outputs are awaited. */
    private void commitFast(final FlatPattern pattern, final long batchCount) {
        takeInputs(pattern, batchCount);
        this.sink.consumeEnergy(pattern, batchCount);
        expectOutputs(pattern, batchCount);
    }

    private void takeInputs(final FlatPattern pattern, final long batchCount) {
        final BigCountTable inventory = this.job.cpuInventory();
        for (int i = 0; i < pattern.inputCount(); i++) {
            final long amount = AmountMath.exactOrNegative(pattern.inputPerExec(i), batchCount);
            final boolean held = amount >= 0L ? inventory.trySubLong(pattern.inputKeyId(i), amount)
                    : inventory.trySubBig(pattern.inputKeyId(i), product(pattern.inputPerExec(i), batchCount));
            if (!held) {
                this.sink.inventoryShort();
            }
        }
    }

    private void expectOutputs(final FlatPattern pattern, final long batchCount) {
        for (int i = 0; i < pattern.outputCount(); i++) {
            final long amount = AmountMath.exactOrNegative(pattern.outputPerExec(i), batchCount);
            if (amount >= 0L) {
                this.job.expectOutputLong(pattern.outputKeyId(i), amount, this.mask);
            } else {
                this.job.expectOutput(pattern.outputKeyId(i), product(pattern.outputPerExec(i), batchCount), this.mask);
            }
        }
    }

    private static BigInteger product(final long perExecution, final long batchCount) {
        return BigInteger.valueOf(perExecution).multiply(BigInteger.valueOf(batchCount));
    }

    private void countDiag(final BatchExecDiag.Counter counter, final long batch) {
        BatchExecDiag.count(this.owner.diagOrNull(), counter, batch);
    }
}
