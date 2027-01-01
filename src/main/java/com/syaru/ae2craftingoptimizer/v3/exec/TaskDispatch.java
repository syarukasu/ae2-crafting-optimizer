package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.BigCounts;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.math.BigInteger;
import java.util.List;

/**
 * The pushes of one task's step ({@link TaskStep}). One provider is asked for all the step may push. Several share
 * the copies as AE2's crafting CPU shares them, one copy per provider per sweep from where the pattern's cycle stands
 * ({@link ProviderRounds}): each is asked once for its share; one that takes less is at its limit and what moved to
 * the providers after it is asked of them, so a large buffer takes its share and no more. The cursor then stands
 * where AE2's cycle stands: after the provider of the last copy when the step pushed all it allowed, where it was
 * when the providers filled up. A provider that takes nothing more is full for the pattern: the (provider, pattern)
 * pair is skipped for the rest of the tick, a busy provider (items in its send list) as a whole. When the providers
 * took less than the step allowed, the step is {@link #saturated} and the task stays out of the tick's later passes.
 *
 * <p>A fast push goes in AE2's order: sized to what the job's inventory and the network's energy cover then, its
 * inputs out before the target is called, its energy drawn once the target took it (the inputs back when it refused);
 * one the energy does not cover waits, as AE2's does. Less than booked is logged ({@link BatchSink#bookingDrift}).</p>
 */
final class TaskDispatch {
    private final BatchExecutor owner;
    private final UnifiedJob job;
    private final BatchSink sink;
    private final WaitingBitMask mask;
    private boolean saturated;
    private final ProviderSkips skips;

    TaskDispatch(final BatchExecutor owner, final UnifiedJob job, final BatchSink sink, final WaitingBitMask mask) {
        this.owner = owner;
        this.job = job;
        this.sink = sink;
        this.mask = mask;
        this.skips = new ProviderSkips(owner, sink);
    }

    /** Whether the last {@link #dispatch} found every provider full before pushing all it allowed. */
    boolean saturated() {
        return this.saturated;
    }

    /** Pushes up to {@code maxAllowed} executions of the task; returns the executions pushed. */
    long dispatch(final TaskState task, final FlatPattern pattern, final List<ProviderBinding> providers,
            final long maxAllowed) {
        this.skips.begin();
        final int count = providers.size();
        if (count == 1) {
            long pushed = Math.max(0L, tryProvider(task, providers.get(0), pattern, maxAllowed));
            this.saturated = pushed < maxAllowed;
            return pushed;
        }
        final ProviderRounds rounds = this.owner.rounds();
        rounds.begin(count);
        this.sink.joinCycle(task, providers);
        do {
            rounds.plan(maxAllowed);
        } while (pushRound(task, pattern, providers, task.roundRobinCursor() % count));
        this.saturated = rounds.settle(task, maxAllowed);
        this.sink.leaveCycle(task, providers);
        return rounds.dealt();
    }

    /** Counts the sweeps over {@code count} providers the last {@link #dispatch}, of {@code pushed} copies, stands for. */
    void swept(final SweepCount sweeps, final int index, final int count, final long pushed) {
        final ProviderRounds rounds = this.owner.rounds();
        final boolean one = count == 1;
        sweeps.swept(index, one ? pushed : rounds.sweeps(), !one && !this.saturated && rounds.endsAmid());
    }

    /** Whether a provider of the task takes batches that count as one operation. */
    static boolean takesWhole(final List<ProviderBinding> providers) {
        for (int i = 0; i < providers.size(); i++) {
            if (providers.get(i).wholeBatches()) {
                return true;
            }
        }
        return false;
    }

    /**
     * One batch that counts as one operation, into the first provider from the cursor on that takes one; whether one
     * went. The task may have more: it is asked again in the tick's next pass.
     */
    boolean dispatchWhole(final TaskState task, final FlatPattern pattern, final List<ProviderBinding> providers,
            final long most, final long left) {
        this.skips.begin();
        final int count = providers.size();
        this.sink.joinCycle(task, providers);
        final int start = task.roundRobinCursor() % count;
        for (int offset = 0; offset < count; offset++) {
            final ProviderBinding binding = providers.get((start + offset) % count);
            final boolean open = binding.wholeBatches() && !this.skips.skipped(binding, binding.pairKey(pattern.patternId()));
            final long pushed = open ? this.sink.pushWhole(binding, pattern, most, left) : 0L;
            if (pushed > 0L) {
                task.decrementByLong(pushed);
                task.advanceCursor(offset + 1L, count);
                this.sink.leaveCycle(task, providers);
                this.saturated = false;
                return true;
            }
        }
        return false;
    }

    /** Asks each provider, from the cursor on, for what the plan still gives it; whether one met its limit. */
    private boolean pushRound(final TaskState task, final FlatPattern pattern, final List<ProviderBinding> providers,
            final int start) {
        final int count = providers.size();
        boolean learned = false;
        for (int offset = 0; offset < count; offset++) {
            final long need = this.owner.rounds().need(offset);
            if (need > 0L) {
                final long got = tryProvider(task, providers.get((start + offset) % count), pattern, need);
                learned |= this.owner.rounds().took(offset, got, need);
            }
        }
        return learned;
    }

    /**
     * Pushes through one provider, asking again while it takes some but not all; the executions pushed, or -1 when
     * the provider or the pair is skipped for the tick. Each push leaves the task at once.
     */
    private long tryProvider(final TaskState task, final ProviderBinding binding, final FlatPattern pattern,
            final long maxBatch) {
        final long pair = binding.pairKey(pattern.patternId());
        if (this.sink.stillFull(binding, pattern)) {
            this.owner.guard().markRejected(pair);
            return 0L;
        }
        if (this.skips.skipped(binding, pair)) {
            Diag.count(Diag.Counter.BATCH_NEGATIVE_SKIPS);
            return -1L;
        }
        return pushAll(task, binding, pattern, maxBatch);
    }

    private long pushAll(final TaskState task, final ProviderBinding binding, final FlatPattern pattern,
            final long maxBatch) {
        final long pair = binding.pairKey(pattern.patternId());
        long pushed = 0L;
        while (pushed < maxBatch) {
            final long got = pushOnce(task, binding, pattern, maxBatch - pushed);
            if (got <= 0L) {
                this.skips.refused(pattern, pair, fastLane(binding, pattern));
                break;
            }
            pushed += got;
            if (pushed < maxBatch && this.sink.providerBusy(binding)) {
                this.owner.guard().markRejected(binding.busyKey());
                break;
            }
            if (pushed < maxBatch && !fastLane(binding, pattern) && this.sink.refusedMore()) {
                this.skips.refused(pattern, pair, false);
                break;
            }
        }
        return pushed;
    }

    private long pushOnce(final TaskState task, final ProviderBinding binding, final FlatPattern pattern,
            final long maxBatch) {
        final long pushed = fastLane(binding, pattern) ? pushFast(binding, pattern, maxBatch)
                : pushSlow(task, binding, pattern, maxBatch);
        task.decrementByLong(pushed);
        return pushed;
    }

    private boolean fastLane(final ProviderBinding binding, final FlatPattern pattern) {
        return AcoFlags.ENABLE_BATCH_EXEC
                && pattern.lane() == DispatchLane.FAST_BATCH
                && binding.fastBatchCapable()
                && !binding.overloadPending()
                && !this.sink.fastDemoted(binding);
    }

    private long pushFast(final ProviderBinding binding, final FlatPattern pattern, final long maxBatch) {
        final long covered = covered(pattern, maxBatch);
        final long accepted = covered <= 0L ? 0L : this.sink.queryFastCapacity(binding, pattern, covered);
        if (accepted <= 0L || !takeInputs(pattern, accepted)) {
            return 0L;
        }
        if (!this.sink.pushFastBatch(binding, pattern, accepted)) {
            putBack(pattern, pattern.inputCount(), accepted);
            return 0L;
        }
        commitFast(pattern, accepted);
        Diag.fastBatch(accepted);
        return accepted;
    }

    /**
     * The executions of {@code maxBatch} the job's inventory, then the network's energy, cover now. The step
     * booked them before; a target's insert may have drawn energy or moved stock since, so what no longer
     * holds is reported ({@link BatchSink#bookingDrift}) and the push takes only what is there.
     */
    private long covered(final FlatPattern pattern, final long maxBatch) {
        final BigCountTable inventory = this.job.cpuInventory();
        long stocked = maxBatch;
        for (int i = 0; i < pattern.inputCount() && stocked > 0L; i++) {
            stocked = BigCounts.boundBatchMultiplier(inventory, pattern.inputKeyId(i), pattern.inputPerExec(i), stocked);
        }
        if (stocked < maxBatch) {
            this.sink.bookingDrift("the job's stock covers fewer copies than the step booked");
        }
        final long powered = stocked <= 0L ? 0L : this.sink.boundByEnergy(pattern, stocked);
        if (powered < stocked) {
            this.sink.bookingDrift("the network's energy covers fewer copies than the step booked");
        }
        return powered;
    }

    /** A slow push; should the provider throw, what it took first still leaves the task, as the sink booked it. */
    private long pushSlow(final TaskState task, final ProviderBinding binding, final FlatPattern pattern,
            final long maxBatch) {
        Diag.count(Diag.Counter.BATCH_SLOW_PASSES);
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

    /**
     * Books a fast push the target took, its inputs out already: energy is drawn, outputs are awaited.
     * Energy not paid in full is reported ({@link BatchSink#bookingDrift}); the push stays booked, as it
     * went, as AE2 does not check its draw either.
     */
    private void commitFast(final FlatPattern pattern, final long batchCount) {
        final boolean paid = this.sink.consumeEnergy(pattern, batchCount);
        expectOutputs(pattern, batchCount);
        if (!paid) {
            this.sink.bookingDrift("the network paid less energy than a fast push drew");
        }
    }

    /**
     * Takes a fast push's inputs out of the CPU inventory before the target is called, as AE2 extracts a
     * copy's inputs before {@code pushPattern}: all or none. One the inventory no longer holds is counted
     * and reported, and the push does not go.
     */
    private boolean takeInputs(final FlatPattern pattern, final long batchCount) {
        final BigCountTable inventory = this.job.cpuInventory();
        for (int i = 0; i < pattern.inputCount(); i++) {
            final long amount = AmountMath.exactOrNegative(pattern.inputPerExec(i), batchCount);
            final boolean held = amount >= 0L ? inventory.trySubLong(pattern.inputKeyId(i), amount)
                    : inventory.trySubBig(pattern.inputKeyId(i), product(pattern.inputPerExec(i), batchCount));
            if (!held) {
                putBack(pattern, i, batchCount);
                this.sink.inventoryShort();
                this.sink.bookingDrift("the job's inventory was short of an input as a fast push took it");
                return false;
            }
        }
        return true;
    }

    /** Puts the first {@code inputs} inputs of {@code batchCount} executions back into the CPU inventory. */
    private void putBack(final FlatPattern pattern, final int inputs, final long batchCount) {
        final BigCountTable inventory = this.job.cpuInventory();
        for (int i = 0; i < inputs; i++) {
            final long amount = AmountMath.exactOrNegative(pattern.inputPerExec(i), batchCount);
            if (amount >= 0L) {
                inventory.restoreLong(pattern.inputKeyId(i), amount);
            } else {
                inventory.restoreBig(pattern.inputKeyId(i), product(pattern.inputPerExec(i), batchCount));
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
}
