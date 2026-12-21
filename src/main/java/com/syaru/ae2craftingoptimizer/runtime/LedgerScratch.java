package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.List;

/**
 * Mount traversal order, temporary keys for seeding a subnet feed, and the one listing counter every relist of the
 * ledger reuses ({@link #listing}), so a steady-state update allocates no counter.
 */
final class LedgerScratch {
    private final KeyCounter listing = new KeyCounter();
    private Object2LongOpenHashMap<AEKey> spare = new Object2LongOpenHashMap<>();
    private final Reference2ObjectOpenHashMap<MEStorage, MountLedger> mounts = new Reference2ObjectOpenHashMap<>();
    private final ObjectArrayList<MountLedger> order = new ObjectArrayList<>();
    private MountTable bound;
    private long tick;

    /** The server tick of the update in progress. */
    long tick() {
        return tick;
    }

    /** Starts an update in server tick {@code now}. */
    void at(long now) {
        tick = now;
    }

    /** The order includes every occurrence, even for repeated references to the same inventory. */
    boolean rebuild(MountTable table, boolean moved) {
        if (!moved && bound == table) {
            return false;
        }
        bound = table;
        order.clear();
        return true;
    }

    SubnetFeed feedOf(MEStorage mount) {
        MountLedger ledger = mounts.get(mount);
        return ledger == null ? null : ledger.feed();
    }

    void indexMounts(MountTable table, LedgerTotals totals, long pass, boolean resync) {
        for (List<MEStorage> priority : table.aco$mounts().values()) {
            for (MEStorage mount : priority) {
                MountLedger ledger = occurrence(mount, pass);
                order.add(ledger);
                ledger.refresh(totals, this, pass, resync);
            }
        }
    }

    /** Resolve duplicate occurrences only while building the ordered traversal. */
    private MountLedger occurrence(MEStorage storage, long pass) {
        MountLedger ledger = mounts.get(storage);
        if (ledger == null) {
            ledger = new MountLedger(storage, CellBinding.bind(storage, tick));
            mounts.put(storage, ledger);
        }
        while (ledger.pass() == pass) {
            ledger = ledger.duplicate(tick);
        }
        return ledger;
    }

    /** Only the topology is stable. Every occurrence still runs its live listing or journal update. */
    void refresh(LedgerTotals totals, long pass, boolean resync) {
        for (int index = 0; index < order.size(); index++) {
            order.get(index).refresh(totals, this, pass, resync);
        }
    }

    void withdrawUnmounted(LedgerTotals totals, long pass) {
        var iterator = mounts.reference2ObjectEntrySet().fastIterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue().withdrawStale(totals, pass)) {
                iterator.remove();
            }
        }
    }

    void forgetMounts(LedgerTotals totals) {
        order.clear();
        bound = null;
        for (MountLedger ledger : mounts.values()) {
            ledger.withdraw(totals);
        }
        mounts.clear();
    }

    /**
     * The listing counter, empty down to its sub-maps: AE2's {@code KeyCounter.clear()} empties each primary key's
     * sub-map but keeps it, so a reused counter would walk one empty sub-map per key it ever held (a polled bus
     * listed after a full cell scan would cost the cell's key count); {@code removeEmptySubmaps} drops them, as
     * AE2's own update does.
     */
    KeyCounter listing() {
        listing.clear();
        listing.removeEmptySubmaps();
        return listing;
    }

    Object2LongOpenHashMap<AEKey> takeSpare() {
        Object2LongOpenHashMap<AEKey> taken = spare;
        taken.clear();
        return taken;
    }

    void giveSpare(Object2LongOpenHashMap<AEKey> returned) {
        returned.clear();
        spare = returned;
    }
}
