package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import java.util.Objects;

/**
 * Unified N-way batch executor for {@link UnifiedJob} (M5).
 *
 * <p>Processes both small and {@code 10^1024} jobs on the exact same hot path: derives the safe
 * {@code long} batch multiplier {@code K} bounded by remaining BigInteger executions, CPU inventory,
 * AE energy, per-tick ops, and target capacity, then subtracts and dispatches in bulk
 * ({@link TaskStep}). Protected against 180s Watchdog stalls via {@link TickGuardState} without any
 * cap on pushes or passes: busy providers skipped as a whole, refused (provider, pattern) pairs
 * skipped for the tick, and a pass that pushes nothing ends the tick. Every further pass spends at least
 * one operation, as AE2's own loop does, so a tick never pushes less than AE2 would. Passes after the
 * first never walk every task again: they visit only the tasks that pushed in the pass before and the
 * waiting tasks whose materials were supplied in it ({@link ActiveTasks}, {@link ParkedTasks}); a full
 * task costs nothing in later passes, even at {@code Integer.MAX_VALUE - 1} operations.</p>
 */
public final class BatchExecutor {
    private final PatternCatalog catalog;
    private final TickGuardState guard;
    /** Task visits of the last {@link #executeTick}, over all its passes. */
    private long lastTaskVisits;
    /** Only primitive work buffers, never the previous job, sink, or mask. */
    private ActiveTasks idle;
    /** The deal of one task over its providers, its buffers kept across ticks ({@link TaskDispatch}). */
    private final ProviderRounds rounds = new ProviderRounds();

    /**
     * Creates a batch executor.
     *
     * @param catalog pattern lookup catalog
     */
    public BatchExecutor(final PatternCatalog catalog) {
        this(catalog, new TickGuardState());
    }

    /**
     * Creates a batch executor with an explicit guard configuration.
     *
     * @param catalog pattern lookup catalog
     * @param guard reusable per-tick structural guard
     */
    public BatchExecutor(final PatternCatalog catalog, final TickGuardState guard) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.guard = Objects.requireNonNull(guard, "guard");
    }

    /**
     * Executes up to {@code opsBudget} operations for {@code job} within one server tick.
     *
     * @param job live unified job
     * @param opsBudget positive CPU / Quantum Computer operation budget for this tick
     * @param sink external AE2 / machine sink
     * @param mask network-wide waiting bitmask
     * @return total number of pattern executions pushed during this tick
     */
    public long executeTick(
            final UnifiedJob job,
            final long opsBudget,
            final BatchSink sink,
            final WaitingBitMask mask) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(mask, "mask");
        if (job.isCancelled() || opsBudget <= 0L) {
            return 0L;
        }
        this.guard.resetForTick();
        final TaskStep step = new TaskStep(this, job, sink, mask);
        long remainingOps = passes(step, opsBudget);
        if (remainingOps == opsBudget && step.liftSeeds()) {
            remainingOps = passes(step, opsBudget);
        }
        this.idle = step.finishedTasks(remainingOps <= 0L);
        this.lastTaskVisits = this.idle.visits();
        return opsBudget - remainingOps;
    }

    /** Runs passes until one pushes nothing or {@code opsBudget} is spent; returns what is left of it. */
    private static long passes(final TaskStep step, final long opsBudget) {
        long remainingOps = opsBudget;
        while (remainingOps > 0L) {
            final long executed = step.runPass(remainingOps);
            // Zero-progress early exit prevents spinning high ops on full/stalled providers.
            if (executed == 0L) {
                break;
            }
            remainingOps -= executed;
        }
        return remainingOps;
    }

    /** Nested callbacks take independent buffers. A throwing step never publishes its unfinished work. */
    ActiveTasks startTasks(int count, AssemblyTurns turns) {
        ActiveTasks active = this.idle;
        this.idle = null;
        if (active == null) {
            active = new ActiveTasks();
        }
        active.start(count, turns);
        return active;
    }

    /**
     * Task visits of the last {@link #executeTick} over all its passes: the first pass visits every
     * task, later passes only the tasks that pushed in the pass before or were supplied in it.
     */
    public long lastTickTaskVisits() {
        return this.lastTaskVisits;
    }

    PatternCatalog catalog() {
        return this.catalog;
    }

    TickGuardState guard() {
        return this.guard;
    }

    ProviderRounds rounds() {
        return this.rounds;
    }
}
