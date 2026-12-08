package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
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
 *   <li>Actual block destruction invokes {@link #onClusterBroken(UnifiedHost)}, which cancels the
 *       job and moves unreturnable items to {@link ReturnStore}; chunk unload only calls
 *       {@code slot.drop()} after NBT save so reload never duplicates items.</li>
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

    /**
     * Called from {@code breakCluster()} when a CPU or Quantum Computer block is actually broken
     * in the world (not on chunk unload): returns held items to the network and stashes any
     * overflow into {@link ReturnStore} immediately so nothing is lost.
     */
    public static void onClusterBroken(UnifiedHost host) {
        cancel(host);
    }

    /**
     * Cancels the CPU's v3 job: held items go back to the network, the rest to the
     * {@link ReturnStore}. Returns whether there was a job.
     */
    public static boolean cancel(UnifiedHost host) {
        UnifiedSlot slot = host.aco$slot();
        GridRuntime<AEKey> current = host.aco$cpuActive() ? RuntimeHost.of(host.aco$grid()) : null;
        if (current != null) {
            slot.restore(host.aco$level(), current);
        }
        UnifiedJob job = slot.job();
        if (job == null) {
            return false;
        }
        if (slot.runtime() != null) {
            slot.runtime().cancel(job.meta().jobId(), storage(host, slot));
        } else {
            // Cluster broke while grid was already offline: flush held items directly into ReturnStore.
            job.flushCpuInventory(storage(host, slot));
        }
        end(host, slot);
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
