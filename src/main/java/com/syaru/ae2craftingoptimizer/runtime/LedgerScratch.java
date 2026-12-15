package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.List;

/**
 * Mount traversal order and temporary keys for seeding a subnet feed. The listing goes to a new {@code KeyCounter}
 * every time ({@link MountLedger}): a reused one keeps an empty sub-map per primary key it ever held.
 */
final class LedgerScratch {
    private Object2LongOpenHashMap<AEKey> spare = new Object2LongOpenHashMap<>();
    private final Reference2ObjectOpenHashMap<MEStorage, MountLedger> mounts = new Reference2ObjectOpenHashMap<>();
    private final ObjectArrayList<MountLedger> order = new ObjectArrayList<>();
    private MountTable bound;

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
            ledger = new MountLedger(storage, CellBinding.bind(storage));
            mounts.put(storage, ledger);
        }
        while (ledger.pass() == pass) {
            ledger = ledger.duplicate();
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
