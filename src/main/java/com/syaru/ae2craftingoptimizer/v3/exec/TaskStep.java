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
    private final BatchExecutor owner;
    private final UnifiedJob job;
    private final BatchSink sink;
    private final WaitingBitMask mask;

    TaskStep(final BatchExecutor owner, final UnifiedJob job, final BatchSink sink, final WaitingBitMask mask) {
        this.owner = owner;
        this.job = job;
        this.sink = sink;
        this.mask = mask;
    }

    /** One pass over every unfinished task; returns the executions pushed. */
    long runPass(final long remainingOps) {
        long executed = 0L;
        for (final TaskState task : this.job.tasks()) {
            if (executed >= remainingOps || budgetCut(executed)) {
                break;
            }
            if (!task.isDone()) {
                executed += step(task, remainingOps - executed);
            }
        }
        return executed;
    }

    /** The slow-path budget is spent and this pass pushed nothing: the tick yields. */
    private boolean budgetCut(final long executed) {
        return executed == 0L && this.owner.guard().isSlowPathBudgetExhausted();
    }

    private long step(final TaskState task, final long remainingOps) {
        final long netVersion = this.sink.networkVersion();
        if (task.isBlockedAt(this.job.cpuInventory().version(), netVersion)) {
            countDiag(Counter.VERSION_SKIP, 0L);
            return 0L;
        }
        final FlatPattern pattern = this.owner.catalog().patternById(task.patternId());
        final List<ProviderBinding> providers = pattern == null ? List.of() : this.sink.providersFor(task.patternId());
        if (providers.isEmpty()) {
            return 0L;
        }
        final long maxByStock = stocked(task, pattern, remainingOps);
        if (maxByStock <= 0L) {
            // Waiting for materials: skipped in O(1) until the inventory or the network changes.
            task.markBlockedAtVersions(this.job.cpuInventory().version(), netVersion);
            task.advanceCursor(1L, providers.size());
            return 0L;
        }
        task.clearBlockedVersion();
        final long maxByEnergy = this.sink.boundByEnergy(pattern, maxByStock);
        return maxByEnergy <= 0L ? 0L : dispatch(task, pattern, providers, maxByEnergy);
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
            }
            if (stopAfter(pushed, task)) {
                break;
            }
        }
        return executed;
    }

    /** After a push the task may be done; after a refusal the slow-path budget may be spent. */
    private boolean stopAfter(final long pushed, final TaskState task) {
        if (pushed > 0L) {
            return task.isDone();
        }
        final boolean cut = pushed == 0L && this.owner.guard().isSlowPathBudgetExhausted();
        if (cut) {
            countDiag(Counter.BUDGET_CUTOFF, 0L);
        }
        return cut;
    }

    /**
     * Pushes through one provider; a refusal is cached as rejected for the rest of the tick. Returns
     * the executions pushed, 0 on refusal, or -1 when the provider was skipped as already rejected.
     */
    private long tryProvider(final ProviderBinding binding, final FlatPattern pattern, final long maxBatch) {
        final TickGuardState guard = this.owner.guard();
        if (guard.isRejected(binding.pairKey())) {
            countDiag(Counter.NEGATIVE_SKIP, 0L);
            return -1L;
        }
        final long pushed = fastLane(binding, pattern) ? pushFast(binding, pattern, maxBatch) : pushSlow(binding, pattern);
        if (pushed <= 0L) {
            guard.markRejected(binding.pairKey());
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
        countDiag(Counter.FAST_BATCH, accepted);
        return accepted;
    }

    private long pushSlow(final ProviderBinding binding, final FlatPattern pattern) {
        if (!this.owner.guard().tryConsumeSlowPathBudget()) {
            return 0L;
        }
        countDiag(Counter.SLOW_PATH, 0L);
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

    private enum Counter { VERSION_SKIP, NEGATIVE_SKIP, BUDGET_CUTOFF, FAST_BATCH, SLOW_PATH }

    private void countDiag(final Counter counter, final long batch) {
        final BatchExecDiag diag = this.owner.diagOrNull();
        if (diag == null) {
            return;
        }
        switch (counter) {
            case VERSION_SKIP -> diag.recordInventoryVersionSkip();
            case NEGATIVE_SKIP -> diag.recordNegativeCacheSkip();
            case BUDGET_CUTOFF -> diag.recordBudgetCutoff();
            case FAST_BATCH -> diag.recordFastBatch(batch);
            default -> diag.recordSlowPath();
        }
    }
}
