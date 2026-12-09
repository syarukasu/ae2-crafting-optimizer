package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.util.UUID;

/**
 * The life of a CPU's v3 job: each tick it is restored if saved, registered with its CPU's current
 * grid, and run by the v3 executor with the CPU's operation budget (co-processors + 1, as AE2).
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
 *       the network and the rest drops into the world; what cannot drop goes to the {@link ReturnStore}.</li>
 * </ul>
 */
public final class UnifiedJobs {
    private UnifiedJobs() {
    }

    /** One server tick of {@code host}; false once it has nothing left to do. */
    static boolean tick(UnifiedHost host, long serverTick) {
        UnifiedSlot slot = host.aco$slot();
        if (host.aco$cpuGone()) {
            slot.drop();
            return false;
        }
        GridRuntime<AEKey> runtime = RuntimeHost.of(host.aco$grid());
        if (runtime == null) {
            slot.park();
        } else {
            place(host, slot, runtime, serverTick);
        }
        if (slot.tables().remark(slot.stamp())) {
            host.aco$markDirty();
        }
        return slot.busy();
    }

    /** The CPU is on the grid of {@code runtime}: its job joins it, and runs while the CPU is active. */
    private static void place(UnifiedHost host, UnifiedSlot slot, GridRuntime<AEKey> runtime, long serverTick) {
        boolean active = host.aco$cpuActive();
        if (active) {
            slot.restore(host.aco$level(), runtime, host.aco$codecs());
        }
        slot.moveTo(runtime);
        if (active) {
            run(host, slot, serverTick);
        }
    }

    private static void run(UnifiedHost host, UnifiedSlot slot, long serverTick) {
        UnifiedJob job = slot.job();
        if (job == null) {
            return;
        }
        UUID id = job.meta().jobId();
        GridRuntime<AEKey> runtime = slot.runtime();
        slot.sink().begin(host, runtime.waitingMask(), serverTick);
        long pushed = runtime.tickJob(id, host.aco$coProcessors() + 1L, slot.sink(), storage(host, slot));
        if (runtime.jobs().get(id) == null) {
            end(host, slot);
        } else if (pushed > 0) {
            host.aco$markDirty();
        }
    }

    private static UnifiedStorage storage(UnifiedHost host, UnifiedSlot slot) {
        return new UnifiedStorage(host.aco$grid(), host.aco$src(), slot.tables().leftovers());
    }

    /**
     * A CPU block's chunk unloads ({@code AENetworkBlockEntity.onChunkUnloaded}; the chunk was saved just
     * before). Only the core block saves the CPU, so only its unload drops the job: out of the grid's
     * runtime, the waiting mask and the ticker, with nothing returned or stashed. The CPU re-formed on
     * reload restores the job from the core's NBT; this CPU object is never ticked again, and a later
     * {@code breakCluster} of it finds nothing to cancel.
     */
    public static void onChunkUnloaded(Object cluster, boolean coreBlock) {
        if (coreBlock && cluster instanceof UnifiedHost host) {
            host.aco$slot().unload();
            UnifiedTicker.unregister(host);
        }
    }

    /**
     * The CPU's blocks are broken ({@code CraftingBlockEntity.breakCluster}, not a chunk unload), and it
     * goes as AE2's own CPU goes: the job is cancelled, held items return to the network, and what the
     * network does not take drops into the world through {@code drops}. What cannot drop (beyond AE2's
     * drop limit, fluids and other non-item keys, amounts beyond a long) goes to the {@link ReturnStore}.
     * A job still in saved state (the grid was offline, so it was never restored) is read with the host's
     * codecs and handled the same way.
     */
    public static void onClusterBroken(UnifiedHost host, BreakDrops drops) {
        UnifiedSlot slot = host.aco$slot();
        if (release(host, slot, true)) {
            BigCountTable leftovers = slot.tables().leftovers();
            leftovers.forEachNonZero(id -> dropOne(drops, leftovers, id));
            end(host, slot);
        }
    }

    /** Drops what {@code drops} can of one key; the rest stays in {@code leftovers}. */
    private static void dropOne(BreakDrops drops, BigCountTable leftovers, int keyId) {
        AEKey key = KeyIndex.GLOBAL.key(keyId);
        if (key == null) {
            return;
        }
        long dropped = drops.drop(key, leftovers.getLongClamped(keyId));
        if (dropped > 0) {
            leftovers.trySubLong(keyId, dropped);
        }
    }

    /**
     * Cancels the CPU's v3 job: held items go back to the network, the rest to the
     * {@link ReturnStore}. Returns whether there was a job.
     */
    public static boolean cancel(UnifiedHost host) {
        UnifiedSlot slot = host.aco$slot();
        if (!release(host, slot, false)) {
            return false;
        }
        end(host, slot);
        return true;
    }

    /**
     * Ends the CPU's job and returns what it holds to the network; what the network does not take joins
     * the slot's leftovers. A job still in saved state is read only when {@code saved} is set (a broken
     * CPU); otherwise it stays saved. Returns whether there was a job.
     */
    private static boolean release(UnifiedHost host, UnifiedSlot slot, boolean saved) {
        GridRuntime<AEKey> current = host.aco$cpuActive() ? RuntimeHost.of(host.aco$grid()) : null;
        if (current != null) {
            slot.restore(host.aco$level(), current, host.aco$codecs());
        }
        if (slot.job() != null) {
            releaseLive(host, slot);
            return true;
        }
        return saved && releaseSaved(host, slot);
    }

    /** The live job: cancelled in its runtime, or, not registered with one, its inventory returned. */
    private static void releaseLive(UnifiedHost host, UnifiedSlot slot) {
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

    /** Cancels the job of {@code jobId} if it runs on {@code host}. */
    public static boolean cancel(UnifiedHost host, UUID jobId) {
        UnifiedJob job = host.aco$slot().job();
        return job != null && job.meta().jobId().equals(jobId) && cancel(host);
    }

    /** The job ended: nothing more is owed, what could not be stored is moved out, the CPU is free. */
    private static void end(UnifiedHost host, UnifiedSlot slot) {
        slot.unbind();
        slot.tables().owed().clearAll();
        ReturnStores.active().stash(host.aco$grid(), host.aco$level(), slot.tables().leftovers());
        host.aco$markDirty();
    }
}
