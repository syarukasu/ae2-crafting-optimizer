package com.syaru.ae2craftingoptimizer.optimization.waiting;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

/**
 * The exact keys one CPU currently waits for, mirrored into the bound grid index.
 *
 * <p>Every {@code waitingFor} mutation in AE2 and Advanced AE reaches the CPU's {@code postChange}
 * through the list's change listener ({@link #onChange}, O(1)). Paths that replace the job or read
 * NBT before the job field is assigned are reconciled by {@link #resync}.</p>
 */
public final class WaitingKeyTracker {
    private final ObjectOpenHashSet<AEKey> keys = new ObjectOpenHashSet<>();
    private final int cpuKind;
    private CraftingWaitingIndex owner;
    private int epoch;
    private boolean special;

    /** @param cpuKind the {@link WaitingIndexAudit} bit that proves this CPU class accepts exact keys only */
    public WaitingKeyTracker(int cpuKind) {
        this.cpuKind = cpuKind;
    }

    /** {@code postChange(key)}: one inventory or waitingFor row of the CPU changed. */
    public void onChange(AEKey key, Object job) {
        boolean waiting = waitingAmount(job, key) > 0;
        if (waiting ? keys.add(key) : keys.remove(key)) {
            notifyKey(liveOwner(), key, waiting ? 1 : -1);
        }
    }

    /** Job submitted, finished, cancelled or restored from NBT: compare every key with the job. */
    public void resync(Object job, IGrid grid) {
        CraftingWaitingIndex index = liveOwner();
        if (index == null && job != null) {
            requestRebuild(grid);
        }
        reconcile(job, index);
    }

    /** Called by a rebuilding index after it cleared its counts. */
    public void bind(CraftingWaitingIndex index, int boundEpoch, Object job) {
        keys.clear();
        special = false;
        owner = index;
        epoch = boundEpoch;
        reconcile(job, index);
    }

    /** Whether this CPU currently counts as a special waiter (fixtures). */
    public boolean isSpecial() {
        return special;
    }

    private void reconcile(Object job, CraftingWaitingIndex index) {
        KeyCounter waiting = waitingCounter(job);
        removeAbsent(waiting, index);
        addPresent(waiting, index);
        boolean nowSpecial = job != null && (waiting == null || !WaitingIndexAudit.verified(cpuKind));
        if (nowSpecial != special) {
            special = nowSpecial;
            notifySpecial(index, nowSpecial ? 1 : -1);
        }
    }

    private void removeAbsent(KeyCounter waiting, CraftingWaitingIndex index) {
        ObjectIterator<AEKey> iterator = keys.iterator();
        while (iterator.hasNext()) {
            AEKey key = iterator.next();
            if (waiting == null || waiting.get(key) <= 0) {
                iterator.remove();
                notifyKey(index, key, -1);
            }
        }
    }

    private void addPresent(KeyCounter waiting, CraftingWaitingIndex index) {
        if (waiting == null) {
            return;
        }
        for (Object2LongMap.Entry<AEKey> entry : waiting) {
            if (entry.getLongValue() > 0 && keys.add(entry.getKey())) {
                notifyKey(index, entry.getKey(), 1);
            }
        }
    }

    private CraftingWaitingIndex liveOwner() {
        return owner != null && owner.isCurrent(epoch) ? owner : null;
    }

    private static void requestRebuild(IGrid grid) {
        CraftingWaitingIndex index = CraftingWaitingIndex.of(grid);
        if (index != null) {
            index.markDirty();
        }
    }

    private static void notifyKey(CraftingWaitingIndex index, AEKey key, int delta) {
        if (index != null) {
            index.onWaitingKeyDelta(key, delta);
        }
    }

    private static void notifySpecial(CraftingWaitingIndex index, int delta) {
        if (index != null) {
            index.onSpecialWaiterDelta(delta);
        }
    }

    private static long waitingAmount(Object job, AEKey key) {
        return job instanceof CraftingJobTransactionAccess access ? access.aco$getWaitingForAmount(key) : 0L;
    }

    private static KeyCounter waitingCounter(Object job) {
        return job instanceof CraftingJobTransactionAccess access
                && access.aco$getWaitingFor() instanceof ListCraftingInventory list ? list.list : null;
    }
}
