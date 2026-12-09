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
 *   <li>Any mutation to held inventory or owed counts (including ticks where {@code JobDraws} drew
 *       materials but {@code pushed == 0}) marks the host dirty so CPU NBT stays in sync with the
 *       network.</li>
 *   <li>Actual block destruction invokes {@link #onClusterBroken(UnifiedHost, BreakDrops)}, which
 *       cancels the job as AE2 does: held items return to the network and the rest drops into the
 *       world; chunk unload only calls {@code slot.drop()} after NBT save so reload never duplicates
 *       items.</li>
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
        GridRuntime<AEKey> runtime = host.aco$cpuActive() ? RuntimeHost.of(host.aco$grid()) : null;
        if (runtime == null) {
            return slot.busy();
        }
        slot.restore(host.aco$level(), runtime);
        slot.moveTo(runtime);
        run(host, slot, serverTick);
        return slot.busy();
    }

    private static void run(UnifiedHost host, UnifiedSlot slot, long serverTick) {
        UnifiedJob job = slot.job();
        if (job == null) {
            return;
        }
        UUID id = job.meta().jobId();
        GridRuntime<AEKey> runtime = slot.runtime();
        long heldBefore = job.cpuInventory().version();
        long owedBefore = slot.tables().owed().version();
        slot.sink().begin(host, runtime.waitingMask(), serverTick);
        long pushed = runtime.tickJob(id, host.aco$coProcessors() + 1L, slot.sink(), storage(host, slot));
        if (runtime.jobs().get(id) == null) {
            end(host, slot);
        } else if (pushed > 0
                || job.cpuInventory().version() != heldBefore
                || slot.tables().owed().version() != owedBefore) {
            host.aco$markDirty();
        }
    }

    private static UnifiedStorage storage(UnifiedHost host, UnifiedSlot slot) {
        return new UnifiedStorage(host.aco$grid(), host.aco$src(), slot.tables().leftovers());
    }

    /** {@link #onClusterBroken(UnifiedHost, BreakDrops, JobCodecs)} with AE2's codecs. */
    public static void onClusterBroken(UnifiedHost host, BreakDrops drops) {
        onClusterBroken(host, drops, JobCodecs.AE2);
    }

    /**
     * The CPU's blocks are broken ({@code CraftingBlockEntity.breakCluster}, not a chunk unload), and it
     * goes as AE2's own CPU goes: the job is cancelled, held items return to the network, and what the
     * network does not take drops into the world through {@code drops}. A job still in saved state (the
     * grid was offline, so it was never restored) is read with {@code codecs} and handled the same way.
     */
    public static void onClusterBroken(UnifiedHost host, BreakDrops drops, JobCodecs codecs) {
        UnifiedSlot slot = host.aco$slot();
        if (release(host, slot, codecs)) {
            BigCountTable leftovers = slot.tables().leftovers();
            leftovers.forEachNonZero(id -> dropOne(drops, id, leftovers.getLongClamped(id)));
            leftovers.clearAll();
            end(host, slot);
        }
    }

    private static void dropOne(BreakDrops drops, int keyId, long amount) {
        AEKey key = KeyIndex.GLOBAL.key(keyId);
        if (key != null) {
            drops.drop(key, amount);
        }
    }

    /**
     * Cancels the CPU's v3 job: held items go back to the network, the rest to the
     * {@link ReturnStore}. Returns whether there was a job.
     */
    public static boolean cancel(UnifiedHost host) {
        UnifiedSlot slot = host.aco$slot();
        if (!release(host, slot, null)) {
            return false;
        }
        end(host, slot);
        return true;
    }

    /**
     * Ends the CPU's job and returns what it holds to the network; what the network does not take joins
     * the slot's leftovers. A job still in saved state is read only when {@code codecs} is given (a
     * broken CPU); otherwise it stays saved. Returns whether there was a job.
     */
    private static boolean release(UnifiedHost host, UnifiedSlot slot, JobCodecs codecs) {
        GridRuntime<AEKey> current = host.aco$cpuActive() ? RuntimeHost.of(host.aco$grid()) : null;
        if (current != null) {
            slot.restore(host.aco$level(), current);
        }
        if (slot.job() != null) {
            releaseLive(host, slot);
            return true;
        }
        return codecs != null && releaseSaved(host, slot, codecs);
    }

    /** The live job: cancelled in its runtime, or, never registered with one, its inventory returned. */
    private static void releaseLive(UnifiedHost host, UnifiedSlot slot) {
        UnifiedJob job = slot.job();
        if (slot.runtime() != null) {
            slot.runtime().cancel(job.meta().jobId(), storage(host, slot));
        } else {
            job.flushCpuInventory(storage(host, slot));
        }
    }

    private static boolean releaseSaved(UnifiedHost host, UnifiedSlot slot, JobCodecs codecs) {
        BigCountTable held = new BigCountTable();
        if (!slot.takeSavedInventory(held, codecs)) {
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
