package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PushScope;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumJobDriver;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.UUID;

/**
 * Runs the {@link com.syaru.ae2craftingoptimizer.v3.quantum.QuantumClusterEngine}'s calls on the jobs of
 * one CPU: a tick of a job in its grid's runtime, and the three ways a job leaves the CPU. {@code drops}
 * is set only for broken blocks. A tick's driver ({@link #ticking}) only notes that the CPU's saved state
 * changed: {@link UnifiedJobs#tick} marks the CPU dirty once, at the end of its tick.
 */
final class ClusterDriver implements QuantumJobDriver {
    private final UnifiedHost host;
    private final BreakDrops drops;
    private final boolean deferred;
    private boolean dirty;

    ClusterDriver(UnifiedHost host, BreakDrops drops) {
        this(host, drops, false);
    }

    private ClusterDriver(UnifiedHost host, BreakDrops drops, boolean deferred) {
        this.host = host;
        this.drops = drops;
        this.deferred = deferred;
    }

    /** The driver of one tick of {@code host}: the CPU is marked dirty after the tick, see {@link #dirty}. */
    static ClusterDriver ticking(UnifiedHost host) {
        return new ClusterDriver(host, null, true);
    }

    /** Whether the tick changed the CPU's saved state. */
    boolean dirty() {
        return dirty;
    }

    @Override
    public TickOutcome tickJob(UUID jobId, long opsBudget, long serverTick) {
        UnifiedSlot slot = host.aco$jobs().slot(jobId);
        if (slot == null || slot.job() == null) {
            return new TickOutcome(0L, false, true, BigInteger.ZERO);
        }
        GridRuntime<AEKey> runtime = slot.runtime();
        if (runtime == null) {
            return new TickOutcome(0L, false, false, slot.job().meta().remainingTarget());
        }
        JobSink sink = slot.sink();
        sink.begin(host, runtime.waitingMask(), serverTick);
        sink.craft(slot.front());
        sink.prepareTurns(host.aco$jobs().engine().activeJobCount() > 1);
        long pushed = runtime.tickJob(jobId, slot.paused() ? 0L : opsBudget, sink,
                UnifiedJobs.storage(host, slot));
        if (sink.asked() != PushScope.NONE && runtime.jobs().get(jobId) != null) {
            slot.endAsDone(sink.asked() == PushScope.DONE);
            UnifiedJobs.releaseLive(host, slot);
        }
        if (runtime.jobs().get(jobId) == null) {
            endInCpu(jobId);
            return new TickOutcome(pushed, true, true, BigInteger.ZERO, sink.assembled());
        }
        return new TickOutcome(pushed, pushed > 0, false, slot.job().meta().remainingTarget(), sink.assembled());
    }

    @Override
    public void detachForUnload(UUID jobId) {
        UnifiedSlot slot = host.aco$jobs().remove(jobId);
        if (slot != null) {
            slot.unload();
        }
    }

    @Override
    public void cancelAndReturn(UUID jobId) {
        UnifiedSlot slot = host.aco$jobs().slot(jobId);
        if (slot != null && slot.job() != null) {
            UnifiedJobs.releaseLive(host, slot);
        }
        endInCpu(jobId);
    }

    @Override
    public void breakDropAndStash(UUID jobId) {
        UnifiedSlot slot = host.aco$jobs().slot(jobId);
        if (slot != null && slot.job() != null) {
            UnifiedJobs.releaseLive(host, slot);
            UnifiedJobs.dropLeftovers(drops, slot);
        }
        UnifiedJobs.end(host, jobId);
    }

    @Override
    public void markClusterDirty() {
        if (deferred) {
            dirty = true;
        } else {
            host.aco$markDirty();
        }
    }

    /**
     * The job of {@code jobId} finished or was cancelled on its CPU, which stays: what the network could not take back
     * stays in the CPU, as AE2's {@code finishJob} leaves it ({@link StandardFront#keepUnstored}), before the job ends
     * ({@link UnifiedJobs#end}). A broken CPU keeps nothing (its blocks are gone): its job ends at once.
     */
    private void endInCpu(UUID jobId) {
        UnifiedSlot slot = host.aco$jobs().slot(jobId);
        if (slot != null && slot.front() != null) {
            slot.front().keepUnstored(slot.tables().leftovers());
        }
        UnifiedJobs.end(host, jobId);
    }
}
