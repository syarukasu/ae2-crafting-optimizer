package com.syaru.ae2craftingoptimizer.optimization.waiting;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.WaitingIndexOwner;
import com.syaru.ae2craftingoptimizer.access.WaitingKeyHost;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.Set;

/**
 * Per-grid count of crafting CPUs waiting for each exact key.
 *
 * <p>{@code insertIntoCpus} may return 0 without visiting any CPU only when no CPU waits for the
 * key and no CPU of the grid can accept anything outside its exact {@code waitingFor} list. Every
 * CPU that cannot be tracked exactly (unknown CPU types, foreign insert hooks, missing accessors)
 * raises {@link #specialWaiterCount} and keeps the native path.</p>
 */
public final class CraftingWaitingIndex {
    private final Object2IntOpenHashMap<AEKey> waitingCounts = new Object2IntOpenHashMap<>();
    private final CraftingService service;
    private int specialWaiterCount;
    private int epoch;
    private boolean dirty = true;

    public CraftingWaitingIndex(CraftingService service) {
        this.service = service;
    }

    /** The index of the grid's crafting service, or null when the gate is not installed there. */
    public static CraftingWaitingIndex of(IGrid grid) {
        return grid != null && grid.getCraftingService() instanceof WaitingIndexOwner owner
                ? owner.aco$waitingIndex() : null;
    }

    /** HEAD gate of {@code insertIntoCpus}: true when no CPU of this grid can take {@code what}. */
    public boolean skips(AEKey what, long amount) {
        if (dirty || specialWaiterCount != 0 || waitingCounts.getInt(what) > 0) {
            return WaitingIndexDiagnostics.passed(specialWaiterCount != 0);
        }
        return WaitingIndexDiagnostics.confirmSkip(service, what, amount);
    }

    /** CPU membership may have changed; the next gate call rebuilds from the live CPUs. */
    public void markDirty() {
        dirty = true;
    }

    /** Whether the gate must rebuild before it may skip (CPU init, NBT load, job end, grid rebuild). */
    public boolean isDirty() {
        return dirty;
    }

    /** Rebuilds the counts from every CPU {@code insertIntoCpus} can reach. Not on the hot path. */
    public void rebuild(Set<CraftingCPUCluster> clusters) {
        waitingCounts.clear();
        specialWaiterCount = WaitingIndexAudit.verified(WaitingIndexAudit.SERVICE) ? 0 : 1;
        epoch++;
        dirty = false;
        for (CraftingCPUCluster cluster : clusters) {
            bind(cluster.craftingLogic);
        }
        // Add-on CPUs (Advanced AE quantum CPUs) are listed through getCpus(); unknown types stay special.
        for (ICraftingCPU cpu : service.getCpus()) {
            if (!(cpu instanceof CraftingCPUCluster)) {
                bind(cpu);
            }
        }
    }

    private void bind(Object host) {
        if (!(host instanceof WaitingKeyHost tracked) || !tracked.aco$bindWaiting(this, epoch)) {
            specialWaiterCount++;
        }
    }

    /** One CPU started (+1) or stopped (-1) waiting for {@code key}; a count reaching 0 is removed. */
    public void onWaitingKeyDelta(AEKey key, int delta) {
        if (waitingCounts.addTo(key, delta) + delta <= 0) {
            waitingCounts.removeInt(key);
        }
    }

    /** One CPU became (+1) or stopped being (-1) a waiter the index cannot describe by exact keys. */
    public void onSpecialWaiterDelta(int delta) {
        specialWaiterCount += delta;
    }

    /** Whether a CPU bound at {@code boundEpoch} still reports into this index. */
    public boolean isCurrent(int boundEpoch) {
        return !dirty && boundEpoch == epoch;
    }

    /** CPUs waiting for {@code key} (diagnostics and fixtures). */
    public int waitingCount(AEKey key) {
        return waitingCounts.getInt(key);
    }

    /** Waiters that force the native path (diagnostics and fixtures). */
    public int specialWaiterCount() {
        return specialWaiterCount;
    }
}
