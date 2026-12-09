package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.hooks.ticking.TickHandler;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoOutputLedger;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlanView;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoUnifiedApi;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The v5 API over AE2: v3 jobs run directly on AE2 CPUs and quantum computers; snapshots list them
 * together with the jobs AE2 and Advanced AE run themselves. Server thread only.
 */
final class AeUnifiedApi implements AcoUnifiedApi<IGrid, AEKey> {
    @Override
    public CompletableFuture<UnifiedPlan> plan(IGrid grid, AEKey key, BigInteger amount) {
        return UnifiedPlanner.plan(grid, key, amount);
    }

    @Override
    public Optional<AcoPlanView<?>> inspectPlan(Object craftingPlan) {
        return AcoV5.inspectPlan(craftingPlan);
    }

    @Override
    public AcoOutputLedger<AEKey> createOutputLedger() {
        return AcoV5.createOutputLedger();
    }

    @Override
    public AcoSubmitResult submit(IGrid grid, UnifiedPlan plan, int targetCpuSlotId) {
        return UnifiedSubmit.submit(grid, plan, targetCpuSlotId, now());
    }

    @Override
    public List<AcoJobSnapshot> snapshotGrid(IGrid grid) {
        return collect(grid, -1);
    }

    @Override
    public List<AcoJobSnapshot> snapshotCpu(IGrid grid, int cpuSlotId) {
        return collect(grid, cpuSlotId);
    }

    @Override
    public boolean cancel(IGrid grid, UUID jobId) {
        for (UnifiedHost host : UnifiedSubmit.hosts(grid)) {
            if (UnifiedJobs.cancel(host, jobId)) {
                return true;
            }
        }
        return Ae2Jobs.cancel(grid, jobId);
    }

    private static List<AcoJobSnapshot> collect(IGrid grid, int slotId) {
        long tick = now();
        ObjectArrayList<AcoJobSnapshot> out = new ObjectArrayList<>();
        GridRuntime<AEKey> runtime = RuntimeHost.of(grid);
        if (runtime != null) {
            out.addAll(slotId < 0 ? runtime.snapshotGrid(tick) : runtime.snapshotCpu(slotId, tick));
        }
        Ae2Jobs.addSnapshots(grid, slotId, tick, out);
        return Collections.unmodifiableList(out);
    }

    static long now() {
        return TickHandler.instance().getCurrentTick();
    }
}
