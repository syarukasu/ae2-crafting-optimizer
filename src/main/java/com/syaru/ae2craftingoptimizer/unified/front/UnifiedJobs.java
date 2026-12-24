package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.codec.UnifiedStorage;
import com.syaru.ae2craftingoptimizer.unified.exec.PushScope;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.quantum.CoprocessorAllocator;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumClusterEngine;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.util.UUID;

/**
 * The life of a CPU's v3 jobs ({@link ClusterJobs}): each tick they are restored if saved, registered
 * with the CPU's current grid, and run by the {@link QuantumClusterEngine}, each with the CPU's whole
 * operation budget (co-processors + 1, as AE2 gives a CPU and Advanced AE each sub-CPU).
 *
 * <p>Save-safety invariants:
 * <ul>
 *   <li>Any change to what the CPU saves (held items, awaited items, owed counts, also between ticks
 *       when an awaited insert arrives) marks the host dirty, so the CPU's NBT stays in step with the
 *       network.</li>
 *   <li>A CPU on no grid (its core's chunk unloaded, its cable cut) is parked: its job leaves the
 *       grid's runtime and the waiting mask, as AE2's {@code insertIntoCpus} reaches only the CPUs of the
 *       grid.</li>
 *   <li>The core's chunk unloading ({@link #onChunkUnloaded}) saved the CPU first: the job is dropped
 *       from the grid, the mask and the ticker, nothing is returned or stashed, and the re-formed CPU
 *       restores it from NBT.</li>
 *   <li>Block destruction ({@link #onClusterBroken}) cancels the job as AE2 does: held items return to
 *       the network and the rest drops into the world; what cannot drop goes to the {@code ReturnStore}.</li>
 * </ul>
 */
public final class UnifiedJobs {
    private UnifiedJobs() {
    }

    /** One server tick of {@code host}; false once it has nothing left to do. */
    static boolean tick(UnifiedHost host, long serverTick) {
        ClusterJobs jobs = host.aco$jobs();
        if (host.aco$cpuGone()) {
            jobs.dropAll();
            return false;
        }
        boolean dirty = true;
        try {
            dirty = run(host, jobs, serverTick);
        } finally {
            boolean remarked = jobs.remark();
            if (remarked || dirty) {
                host.aco$markDirty();
            }
        }
        return jobs.busy();
    }

    /** Runs or parks the jobs; whether the tick changed the CPU's saved state. A tick that throws marks it changed. */
    private static boolean run(UnifiedHost host, ClusterJobs jobs, long serverTick) {
        GridRuntime<AEKey> runtime = RuntimeHost.of(host.aco$grid());
        if (runtime == null) {
            jobs.parkAll();
            return false;
        }
        return place(host, jobs, runtime, serverTick);
    }

    /**
     * The CPU is on the grid of {@code runtime}: its jobs, saved ones restored, join it, and run while the CPU is
     * active. As AE2 reads its CPU's job back when the CPU loads, powered or not, a saved job is restored on the grid
     * whether or not the CPU is active: what it awaits arrives into it, and a cancel reaches it, while the CPU is off.
     * Returns whether their tick changed the CPU's saved state, which {@link #tick} marks once.
     */
    private static boolean place(UnifiedHost host, ClusterJobs jobs, GridRuntime<AEKey> runtime, long serverTick) {
        restore(host, jobs, runtime);
        jobs.moveAll(runtime);
        if (!host.aco$cpuActive()) {
            return false;
        }
        Fronts.cancelCanceled(host);
        Fronts.sweep(host);
        long ops = CoprocessorAllocator.opsPerJob(host.aco$coProcessors());
        ClusterDriver driver = ClusterDriver.ticking(host);
        jobs.engine().tickCluster(ops, serverTick, driver);
        return driver.dirty();
    }

    private static void restore(UnifiedHost host, ClusterJobs jobs, GridRuntime<AEKey> runtime) {
        if (jobs.restoreAll(host.aco$level(), runtime, host.aco$codecs())) {
            attachFronts(host);
            host.aco$capacityChanged();
        }
    }

    /** Reattaches saved slots before deciding whether another legacy job can be admitted. */
    public static void restorePending(UnifiedHost host, GridRuntime<AEKey> runtime) {
        restore(host, host.aco$jobs(), runtime);
    }

    /**
     * Each restored standard craft meets its CPU logic again (restored from the same saved CPU), so its
     * final output goes to its link from the first insert on.
     */
    static void attachFronts(UnifiedHost host) {
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            StandardFront front = slot.front() == null ? host.aco$frontOf(slot.job().meta().jobId()) : null;
            if (front != null && front.job() == null) {
                front.attach(slot.job());
                slot.front(front);
            }
        }
    }

    static UnifiedStorage storage(UnifiedHost host, UnifiedSlot slot) {
        return new UnifiedStorage(host.aco$grid(), host.aco$src(), slot.tables().leftovers());
    }

    /**
     * A CPU block's chunk unloads ({@code AENetworkBlockEntity.onChunkUnloaded}; the chunk was saved just
     * before). Only the core block saves the CPU, so only its unload drops the jobs: out of the grid's
     * runtime, the waiting mask and the ticker, with nothing returned or stashed. The CPU re-formed on
     * reload restores them from the core's NBT; this CPU object is never ticked again, and a later
     * {@code breakCluster} of it finds nothing to cancel.
     */
    public static void onChunkUnloaded(Object cluster, boolean coreBlock) {
        if (coreBlock && cluster instanceof UnifiedHost host) {
            ClusterJobs jobs = host.aco$jobs();
            jobs.engine().onCoreChunkUnloaded(new ClusterDriver(host, null));
            jobs.takeSaved();
            UnifiedTicker.unregister(host);
        }
    }

    /**
     * The CPU's blocks are broken ({@code CraftingBlockEntity.breakCluster}, not a chunk unload), and its
     * jobs go as AE2's own job goes: cancelled, held items back to the network, and what the network does
     * not take drops into the world through {@code drops}. What cannot drop (beyond AE2's drop limit,
     * fluids and other non-item keys, amounts beyond a long) goes to the {@code ReturnStore}. A job still in
     * saved state (the grid was offline, so it was never restored) is read with the host's codecs and
     * handled the same way.
     */
    public static void onClusterBroken(UnifiedHost host, BreakDrops drops) {
        ClusterJobs jobs = host.aco$jobs();
        restoreOnGrid(host, jobs);
        jobs.engine().onClusterBroken(new ClusterDriver(host, drops));
        boolean any = false;
        for (UnifiedSlot slot : jobs.takeSaved()) {
            any |= releaseSaved(host, slot);
            dropLeftovers(drops, slot);
            ReturnStores.active().stash(host.aco$grid(), host.aco$level(), slot.tables().leftovers());
        }
        if (any) {
            host.aco$markDirty();
        }
    }

    /** Drops what {@code drops} can of what {@code slot}'s job left; the rest stays in its leftovers. */
    static void dropLeftovers(BreakDrops drops, UnifiedSlot slot) {
        BigCountTable leftovers = slot.tables().leftovers();
        leftovers.forEachNonZero(id -> dropOne(drops, leftovers, id));
    }

    /** Drops what {@code drops} can of one key; the rest stays in {@code leftovers}. */
    private static void dropOne(BreakDrops drops, BigCountTable leftovers, int keyId) {
        AEKey key = KeyIndex.GLOBAL.keyOf(keyId);
        if (key == null) {
            return;
        }
        long dropped = drops.drop(key, leftovers.getLongClamped(keyId));
        if (dropped > 0) {
            leftovers.trySubLong(keyId, dropped);
        }
    }

    /**
     * Cancels the CPU's v3 jobs: held items go back to the network, the rest to the {@code ReturnStore}.
     * Saved state of a CPU on no grid stays saved. Returns whether there was a job.
     */
    public static boolean cancel(UnifiedHost host) {
        ClusterJobs jobs = host.aco$jobs();
        restoreOnGrid(host, jobs);
        ClusterDriver driver = new ClusterDriver(host, null);
        boolean any = false;
        for (UUID jobId : jobs.liveIds()) {
            any |= PushScope.defers(jobs.slot(jobId).job(), false) || jobs.engine().cancelJob(jobId, driver);
        }
        return any;
    }

    /** Cancels the job of {@code jobId} if it runs on {@code host}. */
    public static boolean cancel(UnifiedHost host, UUID jobId) {
        return finish(host, jobId, false);
    }

    /**
     * Ends the job of {@code jobId} if it runs on {@code host}, its held items back in the network: as done where {@code
     * success}, else as cancelled. A job being pushed ends once that push is booked ({@link PushScope}).
     */
    static boolean finish(UnifiedHost host, UUID jobId, boolean success) {
        ClusterJobs jobs = host.aco$jobs();
        restoreOnGrid(host, jobs);
        UnifiedSlot slot = jobs.slot(jobId);
        if (slot == null) {
            return false;
        }
        if (PushScope.defers(slot.job(), success)) {
            return true;
        }
        slot.endAsDone(success);
        return jobs.engine().cancelJob(jobId, new ClusterDriver(host, null));
    }

    /** Saved jobs of a CPU on a grid, active or not, join its runtime first, so a cancel or break reaches them. */
    private static void restoreOnGrid(UnifiedHost host, ClusterJobs jobs) {
        GridRuntime<AEKey> current = RuntimeHost.of(host.aco$grid());
        if (current != null) {
            restore(host, jobs, current);
        }
    }

    /** The live job: cancelled in its runtime, or, not registered with one, its inventory returned. */
    static void releaseLive(UnifiedHost host, UnifiedSlot slot) {
        UnifiedJob job = slot.job();
        if (slot.runtime() != null) {
            slot.runtime().cancel(job.meta().jobId(), storage(host, slot));
        } else {
            job.flushCpuInventory(storage(host, slot));
        }
    }

    private static boolean releaseSaved(UnifiedHost host, UnifiedSlot slot) {
        BigCountTable held = new BigCountTable();
        if (!slot.takeSavedInventory(held, host.aco$codecs())) {
            return false;
        }
        UnifiedStorage storage = storage(host, slot);
        held.forEachNonZero(id -> storage.returnToNetwork(id, held.getBig(id)));
        return true;
    }

    /**
     * The job of {@code jobId} ended: nothing more is owed, what could not be stored is moved out, its
     * storage is free for the CPU's other jobs and for AE2.
     */
    static void end(UnifiedHost host, UUID jobId) {
        ClusterJobs jobs = host.aco$jobs();
        UnifiedSlot slot = jobs.remove(jobId);
        if (slot == null) {
            return;
        }
        boolean success = slot.job() != null && !slot.job().isCancelled();
        slot.unbind();
        slot.tables().owed().clearAll();
        ReturnStores.active().stash(host.aco$grid(), host.aco$level(), slot.tables().leftovers());
        jobs.engine().finish(jobId);
        host.aco$markDirty();
        host.aco$capacityChanged();
        if (slot.front() != null) {
            slot.front().ended(success);
        }
    }
}
