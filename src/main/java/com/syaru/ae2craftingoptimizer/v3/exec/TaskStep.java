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
import java.util.List;

/** One job's tick inside {@link BatchExecutor}: passes over its tasks and the pushes of each task. */
final class TaskStep {
    /** {@link #step} result of a task that waits for materials. */
    private static final long WAITING = -1L;

    private final BatchExecutor owner;
    private final UnifiedJob job;
    private final BatchSink sink;
    /** The tasks the passes still visit: see {@link ActiveTasks}. */
    private final ActiveTasks active;
    /** The job's fold; without its seeds once {@link #liftSeeds} let them go for the tick. */
    private PassFold fold;
    private final TaskDispatch pushes;

    TaskStep(final BatchExecutor owner, final UnifiedJob job, final BatchSink sink, final WaitingBitMask mask) {
        this.owner = owner;
        this.job = job;
        this.sink = sink;
        this.fold = sink.passFold();
        this.active = owner.startTasks(job.tasks().size(), this.fold.turns());
        this.pushes = new TaskDispatch(owner, job, sink, mask);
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
                executed += settle(index, task, step(index, task, remainingOps - executed));
            }
        }
        return executed;
    }

    /**
     * Keeps a task that pushed in the next pass unless its providers are all full, parks a waiting one;
     * returns the executions pushed.
     */
    private long settle(final int index, final TaskState task, final long pushed) {
        if (pushed > 0L) {
            final AssemblyTurns turns = this.fold.turns();
            if (turns != null) {
                turns.pushed(index, pushed);
            }
            if (!this.pushes.saturated()) {
                this.active.progressed(index);
            }
            return pushed;
        }
        if (pushed == WAITING) {
            this.active.sweeps().starved(index);
            this.active.park(index, task.blockerKeyId(), this.sink);
        }
        return 0L;
    }

    /** The tick is over, for want of operations ({@code spent}) or not: return just the buffers after the last pass. */
    ActiveTasks finishedTasks(final boolean spent) {
        this.active.sweeps().settle(this.job.tasks(), this.sink, spent);
        return this.active;
    }

    /** The operations of the task's pushes (a whole batch is one), 0 when it is full for the tick, or {@link #WAITING}. */
    private long step(final int index, final TaskState task, final long remainingOps) {
        if (stillBlocked(task)) {
            Diag.count(Diag.Counter.BATCH_VERSION_SKIPS);
            return WAITING;
        }
        final FlatPattern pattern = this.owner.catalog().patternById(task.patternId());
        final List<ProviderBinding> providers = pattern == null ? List.of() : this.sink.providersFor(task.patternId());
        if (providers.isEmpty()) {
            return 0L;
        }
        final long whole = TaskDispatch.takesWhole(providers) ? whole(index, task, pattern, providers) : 0L;
        return whole != 0L ? whole : copies(index, task, pattern, providers, remainingOps);
    }

    /** The copies of the task's step, each an operation. */
    private long copies(final int index, final TaskState task, final FlatPattern pattern,
            final List<ProviderBinding> providers, final long remainingOps) {
        final long available = bound(task, pattern, remainingOps);
        final long bound = firstBatch(index, leaveSeeds(index, task, available));
        final long pushed = bound <= 0L ? bound : this.pushes.dispatch(task, pattern, providers, bound);
        this.sink.releaseSlowInputs();
        if (pushed > 0L) {
            this.pushes.swept(this.active.sweeps(), index, providers.size(), pushed);
        }
        return pushed;
    }

    /** One batch that counts as one operation, of all the job's stock covers: 1 where one went, else 0 or {@link #WAITING}. */
    private long whole(final int index, final TaskState task, final FlatPattern pattern,
            final List<ProviderBinding> providers) {
        final long most = leaveSeeds(index, task, bound(task, pattern, Long.MAX_VALUE));
        if (most <= 0L) {
            return most;
        }
        final long left = leaveSeeds(index, task, task.remainingClamped());
        final boolean pushed = this.pushes.dispatchWhole(task, pattern, providers, most, left);
        this.sink.releaseSlowInputs();
        return pushed ? 1L : 0L;
    }

    /**
     * What of {@code available} leaves the tasks that give back what they take one execution's need ({@link
     * BatchSink#leaveSeeds}); a task left with nothing waits for anything to arrive.
     */
    private long leaveSeeds(final int index, final TaskState task, final long available) {
        if (available <= 0L || !this.fold.seeded(index)) {
            return available;
        }
        final long left = this.sink.leaveSeeds(index, available);
        if (left > 0L) {
            return left;
        }
        task.markBlockedAtVersions(this.job.cpuInventory().version(), this.sink.networkVersion());
        return WAITING;
    }

    /**
     * After passes that pushed nothing with nothing awaited: seeds nobody takes hold up the job for nothing, so the tick
     * runs again without them; whether there were any.
     */
    boolean liftSeeds() {
        final PassFold free = this.job.waitingFor().nonZeroCount() > 0 ? null : this.fold.unseeded();
        if (free == null) {
            return false;
        }
        for (int index = 0; index < this.job.tasks().size(); index++) {
            if (this.fold.seeded(index)) {
                this.job.tasks().get(index).clearBlockedVersion();
            }
        }
        this.fold = free;
        this.active.start(this.job.tasks().size(), free.turns());
        return true;
    }

    /** Only a task of an alternating group shares its first turn; an independent one takes what it may. */
    private long firstBatch(final int index, final long available) {
        return available > 1L && this.fold.alternating(index) && this.active.firstTurn()
                ? this.sink.firstBatch(index, available) : available;
    }

    /**
     * How many executions the task's inputs and the network's energy allow, at most {@code remainingOps};
     * short of inputs the task waits for them ({@link #WAITING}; the provider cycle moves on as AE2's
     * would at the end of the tick, {@link SweepCount}).
     */
    private long bound(final TaskState task, final FlatPattern pattern, final long remainingOps) {
        final long maxByStock = stocked(task, pattern, remainingOps);
        if (maxByStock <= 0L) {
            markBlocked(task, pattern);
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
        if (task.blockedInventoryVersion() == TaskState.UNBLOCKED_VERSION) {
            return false;
        }
        final int key = task.blockerKeyId();
        final BigCountTable inventory = this.job.cpuInventory();
        long local = key < 0 ? inventory.version() : inventory.keyVersion(key);
        if (task.blockedInventoryVersion() != local) {
            return false;
        }
        long stored = key < 0 ? this.sink.networkVersion() : this.sink.networkKeyVersion(key);
        return task.blockedNetworkVersion() == stored;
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
        final long cap = Math.min(task.remainingClamped(), remainingOps);
        if (bound >= cap) {
            return bound;
        }
        final long window = Math.min(task.remainingClamped(),
                AmountMath.saturatingMultiply(remainingOps, AcoFlags.DRAW_TICKS));
        return this.sink.drawInputs(pattern, window) ? inventoryBound(task, pattern, remainingOps) : bound;
    }

    private long inventoryBound(final TaskState task, final FlatPattern pattern, final long remainingOps) {
        final long cap = Math.min(task.remainingClamped(), remainingOps);
        if (pattern.lane() == DispatchLane.SLOW_AE2) {
            return this.sink.slowInputsCover(pattern, cap);
        }
        final BigCountTable inventory = this.job.cpuInventory();
        long bound = cap;
        for (int i = 0; i < pattern.inputCount() && bound > 0L; i++) {
            bound = BigCounts.boundBatchMultiplier(inventory, pattern.inputKeyId(i), pattern.inputPerExec(i), bound);
        }
        return bound;
    }
}
