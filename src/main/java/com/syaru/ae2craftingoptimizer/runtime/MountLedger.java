package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/**
 * The last known contribution of one occurrence of a mounted inventory to the network totals. AE2
 * lists an inventory mounted twice twice; every further occurrence has its own ledger in the chain.
 * A mount that lists another grid's storage made only of tracked cells ({@link SubnetWatch}) applies the
 * keys those cells touched and is listed again only when the subnet's mount table or a cell's store changed.
 */
final class MountLedger {
    private final MEStorage storage;
    private final CellBinding cell;
    private final SubnetWatch subnet;
    private Object2LongOpenHashMap<AEKey> rows = new Object2LongOpenHashMap<>();
    private MountLedger next;
    private long pass;

    MountLedger(MEStorage storage, CellBinding cell) {
        this.storage = storage;
        this.cell = cell;
        this.subnet = cell == null ? new SubnetWatch(storage) : null;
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
     * cost O(touched keys); a subnet of tracked cells that did not change costs O(subnet mounts); everything
     * else (storage buses, unknown mounts) is listed and diffed.
     */
    void refresh(LedgerTotals totals, LedgerScratch scratch, long currentPass, boolean forceFull) {
        pass = currentPass;
        if (cell == null) {
            refreshPolled(totals, scratch, forceFull);
            return;
        }
        int mode = forceFull ? CellBinding.FULL : cell.mode(this, storage);
        if (mode == CellBinding.UNCHANGED) {
            diag(Diag.Counter.LEDGER_CELL_SKIPS, 1);
        } else if (mode == CellBinding.JOURNAL) {
            diag(Diag.Counter.LEDGER_DIRTY_KEYS, cell.drain(this, rows, totals));
        } else {
            relist(totals, scratch);
            cell.relisted(rows, storage, totals);
            diag(Diag.Counter.LEDGER_FULL_CELL_SCANS, 1);
            cell.afterFullListing(this, rows);
        }
    }

    /**
     * A mount without a tracked cell: listed, unless it shows a subnet of tracked cells, which costs O(subnet
     * mounts) when none of its cells changed and O(touched keys x subnet mounts) when some did.
     */
    private void refreshPolled(LedgerTotals totals, LedgerScratch scratch, boolean forceFull) {
        int verdict = forceFull ? SubnetWatch.RELIST : subnet.update(rows, totals);
        if (verdict == SubnetWatch.UNCHANGED) {
            diag(Diag.Counter.LEDGER_SUBNET_SKIPS, 1);
            return;
        }
        if (verdict > 0) {
            diag(Diag.Counter.LEDGER_SUBNET_JOURNALS, 1);
            diag(Diag.Counter.LEDGER_SUBNET_KEYS, verdict);
            return;
        }
        relist(totals, scratch);
        subnet.listed();
        diag(Diag.Counter.LEDGER_POLLED_MOUNTS, 1);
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
        if (cell != null) {
            cell.unbind(this, totals);
        } else {
            subnet.forget();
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
