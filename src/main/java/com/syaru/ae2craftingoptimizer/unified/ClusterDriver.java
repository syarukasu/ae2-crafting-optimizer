package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumJobDriver;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.UUID;

/**
 * Runs the {@link com.syaru.ae2craftingoptimizer.v3.quantum.QuantumClusterEngine}'s calls on the jobs of one CPU: a tick of a job in its grid's
 * runtime, and the three ways a job leaves the CPU. {@code drops} is set only for broken blocks.
 */
final class ClusterDriver implements QuantumJobDriver {
    private final UnifiedHost host;
    private final BreakDrops drops;

    ClusterDriver(UnifiedHost host, BreakDrops drops) {
        this.host = host;
        this.drops = drops;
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
        slot.sink().begin(host, runtime.waitingMask(), serverTick);
        long pushed = runtime.tickJob(jobId, opsBudget, slot.sink(), UnifiedJobs.storage(host, slot));
        if (runtime.jobs().get(jobId) == null) {
            UnifiedJobs.end(host, jobId);
            return new TickOutcome(pushed, true, true, BigInteger.ZERO);
        }
        return new TickOutcome(pushed, pushed > 0, false, slot.job().meta().remainingTarget());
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
        UnifiedJobs.end(host, jobId);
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
        host.aco$markDirty();
    }
}
