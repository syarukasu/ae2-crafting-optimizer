package com.syaru.ae2craftingoptimizer.unified.v5;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.runtime.waiting.CpuWaiting;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.job.JobMeta;
import com.syaru.ae2craftingoptimizer.v3.plan.PlanHeader;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;

/**
 * The jobs AE2 and Advanced AE run themselves (terminal and automation crafts on the v2 layer), seen
 * through the v5 API: their id is their crafting link's, their slot the v3 slot of their CPU (a
 * quantum computer's for each of its sub-CPUs).
 */
final class Ae2Jobs {
    private static final long NANOS_PER_TICK = 50_000_000L;

    private Ae2Jobs() {
    }

    /** Adds a snapshot of each own job on {@code grid} (on slot {@code slotId}, or every slot for -1). */
    static void addSnapshots(IGrid grid, int slotId, long tick, List<AcoJobSnapshot> out) {
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            int cpuSlot = slotOf(cpu);
            AcoJobSnapshot snapshot = slotId < 0 || cpuSlot == slotId ? snapshot(cpu, cpuSlot, tick) : null;
            if (snapshot != null) {
                out.add(snapshot);
            }
        }
    }

    private static int slotOf(ICraftingCPU cpu) {
        UnifiedHost host = UnifiedHost.of(cpu);
        return host == null ? -1 : host.aco$jobs().slotId();
    }

    private static AcoJobSnapshot snapshot(ICraftingCPU cpu, int slotId, long tick) {
        CraftingJobStatus status = cpu.getJobStatus();
        JobAccess job = job(cpu);
        GenericStack output = status == null ? null : status.crafting();
        if (job == null || output == null || output.amount() <= 0) {
            return null;
        }
        PlanHeader header = new PlanHeader(KeyIndex.GLOBAL.idOf(output.what()), BigInteger.valueOf(output.amount()),
                BigInteger.ZERO, false);
        long started = tick - status.elapsedTimeNanos() / NANOS_PER_TICK;
        JobMeta meta = new JobMeta(job.aco$link().getCraftingID(), slotId, header, started);
        meta.addCompleted(BigInteger.valueOf(Math.max(0, output.amount() - job.aco$remainingAmount())));
        return meta.snapshot(tick);
    }

    /** Cancels the own job {@code jobId} on {@code grid}; whether there was one. */
    static boolean cancel(IGrid grid, UUID jobId) {
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            JobAccess job = job(cpu);
            if (job != null && jobId.equals(job.aco$link().getCraftingID())) {
                cpu.cancelJob();
                return true;
            }
        }
        return false;
    }

    private static JobAccess job(Object cpu) {
        return cpu instanceof CpuLogicOwner owner && owner.aco$craftingLogic() instanceof CpuWaiting.Host host
                && host.aco$job() instanceof JobAccess job ? job : null;
    }
}
