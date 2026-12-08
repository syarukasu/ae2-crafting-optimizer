package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.ClusterOwner;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import java.math.BigInteger;

/**
 * Submits a complete v3 plan to one idle CPU of a grid, as AE2 submits a job: the CPU must be idle
 * (no job of AE2, Advanced AE or v3) and hold the plan's bytes, and the network must hold the plan's
 * items now ({@code SIMULATE}, up to a long per key). Nothing is taken at submit: the plan's network
 * items are owed and the job draws them a few ticks of work at a time as its tasks need them.
 */
public final class UnifiedSubmit {
    private UnifiedSubmit() {
    }

    /** Each v3-capable CPU of {@code grid} once; a quantum computer stands for its sub-CPUs. */
    public static ObjectArrayList<UnifiedHost> hosts(IGrid grid) {
        ReferenceLinkedOpenHashSet<UnifiedHost> found = new ReferenceLinkedOpenHashSet<>();
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            UnifiedHost host = host(cpu);
            if (host != null) {
                found.add(host);
            }
        }
        found.addAll(UnifiedTicker.on(grid));
        return new ObjectArrayList<>(found);
    }

    /** The v3 host of an AE2 CPU, a quantum computer or one of its sub-CPUs, or null. */
    public static UnifiedHost host(Object cpu) {
        if (cpu instanceof UnifiedHost host) {
            return host;
        }
        return cpu instanceof ClusterOwner owner && owner.aco$cluster() instanceof UnifiedHost host ? host : null;
    }

    /** The crafting storage of {@code host}: an exact capacity registered by an add-on (AQE), else AE2's. */
    public static BigInteger capacity(UnifiedHost host) {
        BigInteger provided = AcoV5.capacityOf(host);
        return provided != null ? provided : BigInteger.valueOf(host.aco$freeBytes());
    }

    public static AcoSubmitResult submit(IGrid grid, UnifiedPlan plan, int targetSlotId, long serverTick) {
        if (!plan.isComplete()) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.INCOMPLETE_PLAN);
        }
        UnifiedHost host = select(grid, plan.header().bytesRequired(), targetSlotId);
        GridRuntime<AEKey> runtime = RuntimeHost.of(grid);
        if (host == null || runtime == null) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.NO_AVAILABLE_CPU);
        }
        if (!inStock(host, plan.extractedFromNetwork())) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.INSUFFICIENT_NETWORK_STOCK);
        }
        UnifiedSlot slot = host.aco$slot();
        UnifiedJob job = runtime.submitDirect(slot.slotId(), plan, serverTick);
        BigCountTable owed = slot.tables().owed();
        BigCountTable held = job.cpuInventory();
        owed.clearAll();
        held.forEachNonZero(id -> owed.setExact(id, held.getBig(id)));
        held.clearAll();
        slot.bind(job, runtime);
        host.aco$markDirty();
        UnifiedTicker.register(host);
        return AcoSubmitResult.accepted(job.meta().jobId());
    }

    /** The idle CPU of slot {@code targetSlotId} (or with the most storage, for -1) holding {@code bytes}. */
    private static UnifiedHost select(IGrid grid, BigInteger bytes, int targetSlotId) {
        UnifiedHost best = null;
        BigInteger bestCapacity = BigInteger.ONE.negate();
        for (UnifiedHost host : hosts(grid)) {
            BigInteger capacity = candidate(host, bytes, targetSlotId);
            if (capacity.compareTo(bestCapacity) > 0) {
                best = host;
                bestCapacity = capacity;
            }
        }
        return best;
    }

    /** The capacity of {@code host} if it may take the job, else -1. */
    private static BigInteger candidate(UnifiedHost host, BigInteger bytes, int targetSlotId) {
        boolean wanted = targetSlotId < 0 || host.aco$slot().slotId() == targetSlotId;
        BigInteger capacity = wanted && idle(host) ? capacity(host) : BigInteger.ONE.negate();
        return capacity.compareTo(bytes) >= 0 ? capacity : BigInteger.ONE.negate();
    }

    private static boolean idle(UnifiedHost host) {
        return host.aco$cpuActive() && !host.aco$ownJobs() && !host.aco$slot().busy();
    }

    /** Whether the network holds each key the plan uses (up to a long per key), taking nothing. */
    private static boolean inStock(UnifiedHost host, BigCountTable wanted) {
        MEStorage inventory = host.aco$grid().getStorageService().getInventory();
        for (int id = 0; id < wanted.capacity(); id++) {
            AEKey key = wanted.isZero(id) ? null : KeyIndex.GLOBAL.key(id);
            long amount = wanted.getLongClamped(id);
            if (key != null && inventory.extract(key, amount, Actionable.SIMULATE, host.aco$src()) < amount) {
                return false;
            }
        }
        return true;
    }
}
