package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.util.UUID;

/**
 * The life of a CPU's v3 job: each tick it is restored if saved, registered with its CPU's current
 * grid, fed owed items, and run by the v3 executor with the CPU's operation budget (co-processors + 1,
 * as AE2), all pushes going through the executor's {@code TickGuardState}. A finished or cancelled
 * job returns what it holds to the network.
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
        UnifiedStorage storage = new UnifiedStorage(host.aco$grid(), host.aco$src(), slot.tables().leftovers());
        storage.retryLeftovers();
        run(host, slot, storage, serverTick);
        return slot.busy();
    }

    private static void run(UnifiedHost host, UnifiedSlot slot, UnifiedStorage storage, long serverTick) {
        UnifiedJob job = slot.job();
        if (job == null) {
            return;
        }
        UUID id = job.meta().jobId();
        GridRuntime<AEKey> runtime = slot.runtime();
        storage.draw(slot.tables().owed(), job.cpuInventory());
        slot.sink().begin(host.aco$grid(), host.aco$level(), runtime.waitingMask(), serverTick);
        long pushed = runtime.tickJob(id, host.aco$coProcessors() + 1L, slot.sink(), storage);
        if (runtime.jobs().get(id) == null) {
            end(host, slot);
        } else if (pushed > 0) {
            host.aco$markDirty();
        }
    }

    /**
     * Cancels the CPU's v3 job: held items go back to the network, the rest stays as leftovers.
     * Returns whether there was a job.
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
        UnifiedStorage storage = new UnifiedStorage(host.aco$grid(), host.aco$src(), slot.tables().leftovers());
        slot.runtime().cancel(job.meta().jobId(), storage);
        end(host, slot);
        return true;
    }

    /** Cancels the job of {@code jobId} if it runs on {@code host}. */
    public static boolean cancel(UnifiedHost host, UUID jobId) {
        UnifiedJob job = host.aco$slot().job();
        return job != null && job.meta().jobId().equals(jobId) && cancel(host);
    }

    private static void end(UnifiedHost host, UnifiedSlot slot) {
        slot.unbind();
        slot.tables().owed().clearAll();
        host.aco$markDirty();
        UnifiedTicker.register(host);
    }

    /**
     * Moves leftovers into {@code inventory} (an AE2 CPU's own, which AE2 stores into the network when
     * it can and drops when the CPU is broken), up to a long per key.
     */
    public static void spill(UnifiedSlot slot, ICraftingInventory inventory) {
        BigCountTable leftovers = slot.tables().leftovers();
        leftovers.forEachNonZero(id -> {
            AEKey key = KeyIndex.GLOBAL.key(id);
            if (key != null) {
                long amount = leftovers.getLongClamped(id);
                inventory.insert(key, amount, Actionable.MODULATE);
                leftovers.subtractUpToLong(id, amount);
            }
        });
    }
}
