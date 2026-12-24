package com.syaru.ae2craftingoptimizer.unified.v5;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.plan.UnifiedPlanner;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoOutputLedger;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlanView;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallDiagnostic;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoUnifiedApi;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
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
public final class AeUnifiedApi implements AcoUnifiedApi<IGrid, AEKey> {
    @Override
    public CompletableFuture<UnifiedPlan> plan(IGrid grid, AEKey key, BigInteger amount) {
        return UnifiedPlanner.plan(grid, key, amount);
    }

    @Override
    public Optional<AcoPlanView<?>> inspectPlan(Object craftingPlan) {
        if (craftingPlan instanceof BigPlan big) {
            boolean runnable = big.known() && !big.is(BigPlan.SIMULATION);
            return Optional.of(new AcoPlanView<>(big.bytes(), !runnable, big.items().crafts()));
        }
        if (craftingPlan instanceof ICraftingPlan plan) {
            Object2ObjectLinkedOpenHashMap<IPatternDetails, BigInteger> times = new Object2ObjectLinkedOpenHashMap<>();
            plan.patternTimes().forEach((pattern, count) -> times.put(pattern, BigInteger.valueOf(count)));
            return Optional.of(new AcoPlanView<>(BigInteger.valueOf(plan.bytes()), plan.simulation(), times));
        }
        return Optional.empty();
    }

    @Override
    public AcoOutputLedger<AEKey> createOutputLedger() {
        return new AcoV5OutputLedger();
    }

    @Override
    public AcoSubmitResult submit(IGrid grid, UnifiedPlan plan, int targetCpuSlotId) {
        return UnifiedSubmit.submit(grid, plan, targetCpuSlotId, RuntimeHost.now());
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

    @Override
    public List<AcoStallDiagnostic<AEKey>> diagnoseGrid(IGrid grid) {
        return AcoV5Diagnostics.of(grid, host -> true, jobId -> true);
    }

    @Override
    public List<AcoStallDiagnostic<AEKey>> diagnoseCpu(IGrid grid, int cpuSlotId) {
        return AcoV5Diagnostics.of(grid, host -> host.aco$jobs().slotId() == cpuSlotId, jobId -> true);
    }

    @Override
    public List<AcoStallDiagnostic<AEKey>> diagnoseJob(IGrid grid, UUID jobId) {
        return AcoV5Diagnostics.of(grid, host -> true, jobId::equals);
    }

    private static List<AcoJobSnapshot> collect(IGrid grid, int slotId) {
        long tick = RuntimeHost.now();
        ObjectArrayList<AcoJobSnapshot> out = new ObjectArrayList<>();
        GridRuntime<AEKey> runtime = RuntimeHost.of(grid);
        if (runtime != null) {
            out.addAll(slotId < 0 ? runtime.snapshotGrid(tick) : runtime.snapshotCpu(slotId, tick));
        }
        Ae2Jobs.addSnapshots(grid, slotId, tick, out);
        return Collections.unmodifiableList(out);
    }
}
