package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/**
 * The last known contribution of one occurrence of a mounted inventory to the network totals. AE2
 * lists an inventory mounted twice twice; every further occurrence has its own ledger in the chain.
 */
final class MountLedger {
    private final MEStorage storage;
    private final CellBinding cell;
    private final ExcessRows excess = new ExcessRows();
    private Object2LongOpenHashMap<AEKey> rows = new Object2LongOpenHashMap<>();
    private MountLedger next;
    private long pass;

    MountLedger(MEStorage storage, CellBinding cell) {
        this.storage = storage;
        this.cell = cell;
    }

    long pass() {
        return pass;
    }

    /** The ledger of the next occurrence of the same inventory. */
    MountLedger duplicate() {
        if (next == null) {
            next = new MountLedger(storage, CellBinding.bind(storage));
        }
        return next;
    }

    /**
     * Brings the contribution up to date. Tracked cells that did not change cost O(1), changed ones
     * cost O(touched keys); everything else (storage buses, unknown mounts) is listed and diffed.
     */
    void refresh(LedgerTotals totals, LedgerScratch scratch, long currentPass, boolean forceFull) {
        pass = currentPass;
        if (cell == null) {
            relist(totals, scratch);
            diag(Diag.Counter.LEDGER_POLLED_MOUNTS, 1);
            return;
        }
        int mode = forceFull ? CellBinding.FULL : cell.mode(this);
        if (mode == CellBinding.UNCHANGED) {
            diag(Diag.Counter.LEDGER_CELL_SKIPS, 1);
        } else if (mode == CellBinding.JOURNAL) {
            diag(Diag.Counter.LEDGER_DIRTY_KEYS, cell.drain(rows, excess, totals));
        } else {
            relist(totals, scratch);
            excess.relisted(rows, cell.cell(), totals);
            diag(Diag.Counter.LEDGER_FULL_CELL_SCANS, 1);
            cell.afterFullListing(this, rows);
        }
    }

    /** Withdraws the occurrences not refreshed in {@code currentPass}; true when this one left. */
    boolean withdrawStale(LedgerTotals totals, long currentPass) {
        if (next != null && next.withdrawStale(totals, currentPass)) {
            next = null;
        }
        if (pass == currentPass) {
            return false;
        }
        withdraw(totals);
        return true;
    }

    /** The inventory left the network: the rows of this and every further occurrence leave the totals. */
    void withdraw(LedgerTotals totals) {
        for (Object2LongMap.Entry<AEKey> row : rows.object2LongEntrySet()) {
            totals.add(row.getKey(), -row.getLongValue());
        }
        rows.clear();
        excess.withdraw(totals);
        if (cell != null) {
            cell.unbind(this);
        }
        if (next != null) {
            next.withdraw(totals);
            next = null;
        }
    }

    private void relist(LedgerTotals totals, LedgerScratch scratch) {
        KeyCounter listing = scratch.listing();
        listing.clear();
        storage.getAvailableStacks(listing);
        Object2LongOpenHashMap<AEKey> fresh = scratch.takeSpare();
        for (Object2LongMap.Entry<AEKey> entry : listing) {
            long now = entry.getLongValue();
            if (now != 0) {
                fresh.put(entry.getKey(), now);
                totals.add(entry.getKey(), now - rows.removeLong(entry.getKey()));
            }
        }
        for (Object2LongMap.Entry<AEKey> gone : rows.object2LongEntrySet()) {
            totals.add(gone.getKey(), -gone.getLongValue());
        }
        scratch.giveSpare(rows);
        rows = fresh;
    }

    private static void diag(Diag.Counter counter, long amount) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(counter, amount);
        }
    }
}
