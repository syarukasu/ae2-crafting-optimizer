package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.BigCounts;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.math.BigInteger;
import java.util.BitSet;
import java.util.List;

/** One job's tick inside {@link BatchExecutor}: passes over its tasks and the pushes of each task. */
final class TaskStep {
    private final BatchExecutor owner;
    private final UnifiedJob job;
    private final BatchSink sink;
    private final WaitingBitMask mask;
    /** Tasks every provider of which was busy or refused them in this tick: left out of later passes. */
    private final BitSet dormant = new BitSet();

    TaskStep(final BatchExecutor owner, final UnifiedJob job, final BatchSink sink, final WaitingBitMask mask) {
        this.owner = owner;
        this.job = job;
        this.sink = sink;
        this.mask = mask;
    }

    /**
     * One pass over every unfinished task that can still push in this tick; returns the executions
     * pushed. A task whose every provider was busy or refused it is dormant for the rest of the tick:
     * the guard would skip each of its providers again, so it is not looked at (no stock check, no
     * draw, no provider walk) while another task keeps the passes going.
     */
    long runPass(final long remainingOps) {
        long executed = 0L;
        final List<TaskState> tasks = this.job.tasks();
        for (int index = 0; index < tasks.size() && executed < remainingOps; index++) {
            final TaskState task = tasks.get(index);
            if (!task.isDone() && !this.dormant.get(index)) {
                executed += step(task, index, remainingOps - executed);
            }
        }
        return executed;
    }

    private long step(final TaskState task, final int index, final long remainingOps) {
        if (stillBlocked(task)) {
            countDiag(Counter.VERSION_SKIP, 0L);
            return 0L;
        }
        final FlatPattern pattern = this.owner.catalog().patternById(task.patternId());
        final List<ProviderBinding> providers = pattern == null ? List.of() : this.sink.providersFor(task.patternId());
        if (providers.isEmpty()) {
            return 0L;
        }
        final long bound = bound(task, pattern, providers.size(), remainingOps);
        if (bound <= 0L) {
            return 0L;
        }
        final long pushed = dispatch(task, pattern, providers, bound);
        if (pushed == 0L) {
            this.dormant.set(index);
        }
        return pushed;
    }

    /**
     * How many executions the task's inputs and the network's energy allow, at most {@code remainingOps};
     * short of inputs the task waits for them (and the provider cycle moves on as AE2's would).
     */
    private long bound(final TaskState task, final FlatPattern pattern, final int providers,
            final long remainingOps) {
        final long maxByStock = stocked(task, pattern, remainingOps);
        if (maxByStock <= 0L) {
            markBlocked(task, pattern);
            task.advanceCursor(1L, providers);
            return 0L;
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
            countDiag(Counter.NEGATIVE_SKIP, 0L);
            return -1L;
        }
        if (this.sink.providerBusy(binding)) {
            guard.markRejected(binding.busyKey());
            countDiag(Counter.NEGATIVE_SKIP, 0L);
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
        countDiag(Counter.FAST_BATCH, accepted);
        return accepted;
    }

    private long pushSlow(final ProviderBinding binding, final FlatPattern pattern) {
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

    private enum Counter { VERSION_SKIP, NEGATIVE_SKIP, FAST_BATCH, SLOW_PATH }

    private void countDiag(final Counter counter, final long batch) {
        final BatchExecDiag diag = this.owner.diagOrNull();
        if (diag == null) {
            return;
        }
        switch (counter) {
            case VERSION_SKIP -> diag.recordInventoryVersionSkip();
            case NEGATIVE_SKIP -> diag.recordNegativeCacheSkip();
            case FAST_BATCH -> diag.recordFastBatch(batch);
            default -> diag.recordSlowPath();
        }
    }
}
