package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.unified.exec.AddOns;
import com.syaru.ae2craftingoptimizer.unified.exec.JobDraws;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedSlot;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.quantum.ClusterCapacityAccounting;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import java.math.BigInteger;
import java.util.Comparator;

/**
 * Submits a complete v3 plan to one CPU of a grid, as AE2 submits a job: an AE2 CPU must be idle (no
 * job of AE2 or v3), a quantum computer takes any number of jobs beside its own, and the CPU's free
 * storage must hold the plan's bytes (reserved exactly by its {@link ClusterJobs}), and the network must hold the plan's
 * items now ({@code SIMULATE}, up to a long per key). The plan's network items are then taken at once, as
 * AE2 takes a job's items at submit ({@link JobDraws#drawAll}). A draw that comes short of a key (stock that
 * moved since the check) refuses the job and puts back what was drawn, as AE2 does; only the part of a key beyond
 * a long, which no AE2 job holds, stays owed, and the job draws it as its tasks need it.
 */
public final class UnifiedSubmit {
    private UnifiedSubmit() {
    }

    /** Each v3-capable CPU of {@code grid} once; a quantum computer stands for its sub-CPUs. */
    public static ObjectArrayList<UnifiedHost> hosts(IGrid grid) {
        ReferenceLinkedOpenHashSet<UnifiedHost> found = new ReferenceLinkedOpenHashSet<>();
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            UnifiedHost host = UnifiedHost.of(cpu);
            if (host != null) {
                found.add(host);
            }
        }
        found.addAll(UnifiedTicker.on(grid));
        return new ObjectArrayList<>(found);
    }

    /**
     * The free crafting storage of {@code host}, its v3 jobs' reservations taken out: an exact capacity
     * registered by an add-on (AQE), else the CPU's own.
     */
    public static BigInteger capacity(UnifiedHost host) {
        BigInteger provided = AddOns.registry().resolvePhysicalCapacity(host).orElse(null);
        return provided != null ? provided : BigInteger.valueOf(host.aco$freeBytes());
    }

    /** Whether {@code cpu} is a v3 CPU that may take a job of {@code bytes} now (the confirm screen's list). */
    public static boolean takes(Object cpu, BigInteger bytes) {
        UnifiedHost host = UnifiedHost.of(cpu);
        return host != null && holds(host, bytes);
    }

    /** {@link #submit(IGrid, UnifiedPlan, int, IActionSource, long)} by no player. */
    public static AcoSubmitResult submit(IGrid grid, UnifiedPlan plan, int targetSlotId, long serverTick) {
        return submit(grid, plan, targetSlotId, IActionSource.empty(), serverTick);
    }

    /** Submits {@code plan} to the CPU of slot {@code targetSlotId}, or for -1 to the one {@link CpuChoice} picks for {@code source}. */
    public static AcoSubmitResult submit(IGrid grid, UnifiedPlan plan, int targetSlotId, IActionSource source,
            long serverTick) {
        if (!plan.isComplete()) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.INCOMPLETE_PLAN);
        }
        UnifiedHost host = targetSlotId < 0 ? automatic(grid, plan, source) : chosen(grid, plan, targetSlotId);
        GridRuntime<AEKey> runtime = RuntimeHost.of(grid);
        if (host == null || runtime == null) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.NO_AVAILABLE_CPU);
        }
        if (!inStock(host, plan.extractedFromNetwork())) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.INSUFFICIENT_NETWORK_STOCK);
        }
        ClusterJobs jobs = host.aco$jobs();
        UnifiedSlot slot = new UnifiedSlot();
        UnifiedJob job = runtime.submitDirect(jobs.slotId(), plan, serverTick);
        reserve(jobs, job, runtime, plan.header().bytesRequired());
        BigCountTable emitted = plan.emitted();
        emitted.forEachNonZero(id -> job.expectOutput(id, emitted.getBig(id), runtime.waitingMask()));
        if (!take(host, runtime, job, slot.tables().owed())) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.INSUFFICIENT_NETWORK_STOCK);
        }
        slot.bind(job, runtime);
        jobs.add(slot);
        host.aco$capacityChanged();
        host.aco$markDirty();
        UnifiedTicker.register(host);
        return AcoSubmitResult.accepted(job.meta().jobId());
    }

    /** Reserves the CPU storage of {@code job}; a CPU chosen for its free storage that refuses it is a broken invariant. */
    private static void reserve(ClusterJobs jobs, UnifiedJob job, GridRuntime<AEKey> runtime, BigInteger bytes) {
        if (!jobs.engine().trySubmit(jobs.reservation(job, bytes, false))) {
            runtime.jobs().remove(job.meta().jobId());
            throw new IllegalStateException("a CPU chosen for its free storage refused the job");
        }
    }

    /**
     * The plan's network items, owed and then drawn at once ({@link JobDraws#drawAll}); false when the draw came short
     * ({@link JobDraws#drewShort}) and the submit was undone. A draw that throws, or comes short, is undone whole
     * ({@link SubmitRollback}): nothing drawn is lost, nothing stays owed or reserved, and the job leaves the runtime.
     */
    private static boolean take(UnifiedHost host, GridRuntime<AEKey> runtime, UnifiedJob job, BigCountTable owed) {
        BigCountTable held = job.cpuInventory();
        owed.clearAll();
        held.forEachNonZero(id -> owed.setExact(id, held.getBig(id)));
        held.clearAll();
        try {
            JobDraws.drawAll(host.aco$grid(), host.aco$src(), owed, held);
        } catch (Throwable failure) {
            Throwable undo = SubmitRollback.undo(host, runtime, job, owed);
            if (undo != null) {
                failure.addSuppressed(undo);
            }
            throw failure;
        }
        if (JobDraws.drewShort(owed, held)) {
            SubmitRollback.refuse(host, runtime, job, owed);
            return false;
        }
        return true;
    }

    /** The CPU of slot {@code targetSlotId} if it takes the plan. */
    private static UnifiedHost chosen(IGrid grid, UnifiedPlan plan, int targetSlotId) {
        for (UnifiedHost host : hosts(grid)) {
            if (host.aco$jobs().slotId() == targetSlotId && fits(host, plan)) {
                return host;
            }
        }
        return null;
    }

    /** The CPU an order of {@code source} takes by itself ({@link CpuChoice}), or null where none takes the plan. */
    private static UnifiedHost automatic(IGrid grid, UnifiedPlan plan, IActionSource source) {
        Comparator<UnifiedHost> order = CpuChoice.order();
        UnifiedHost best = null;
        for (UnifiedHost host : hosts(grid)) {
            boolean takes = CpuChoice.takes(host, source) && fits(host, plan);
            if (takes && (best == null || order.compare(host, best) < 0)) {
                best = host;
            }
        }
        return best;
    }

    /**
     * Whether {@code host} takes the plan's bytes; for a plan that awaits emitted items, only a CPU whose logic reports its
     * awaited items to the level emitters that make them ({@link UnifiedHost#aco$reportsOrderWaits}), as AE2's own job on
     * that CPU would.
     */
    private static boolean fits(UnifiedHost host, UnifiedPlan plan) {
        return (plan.emitted().nonZeroCount() == 0 || host.aco$reportsOrderWaits())
                && holds(host, plan.header().bytesRequired());
    }

    /**
     * Whether {@code host} may take a job of {@code bytes} now. The engine reserves from what the CPU's own jobs hold plus
     * what is free, so its accounting matches the CPU's at every submit.
     */
    private static boolean holds(UnifiedHost host, BigInteger bytes) {
        if (!accepts(host)) {
            return false;
        }
        ClusterCapacityAccounting accounting = host.aco$jobs().engine().accounting();
        accounting.updatePhysicalCapacity(accounting.reservedTotal().add(capacity(host)));
        return accounting.canFit(bytes);
    }
    /** Whether {@code host} may start a job: active, no own AE2 job, below its job limit. */
    private static boolean accepts(UnifiedHost host) {
        return host.aco$cpuActive() && !host.aco$ownJobs() && host.aco$jobs().accepts();
    }

    /** Whether the network holds each key the plan uses (up to a long per key), taking nothing. */
    private static boolean inStock(UnifiedHost host, BigCountTable wanted) {
        MEStorage inventory = host.aco$grid().getStorageService().getInventory();
        for (int id = 0; id < wanted.capacity(); id++) {
            AEKey key = wanted.isZero(id) ? null : KeyIndex.GLOBAL.keyOf(id);
            long amount = wanted.getLongClamped(id);
            if (key != null && inventory.extract(key, amount, Actionable.SIMULATE, host.aco$src()) < amount) {
                return false;
            }
        }
        return true;
    }
}
