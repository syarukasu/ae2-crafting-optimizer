package com.syaru.ae2craftingoptimizer.runtime.ledger;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/**
 * The last known contribution of one occurrence of a mounted inventory to the network totals. AE2
 * lists an inventory mounted twice twice; every further occurrence has its own ledger in the chain.
 * A mount that shows another grid's network storage reads that grid's ledger ({@link SubnetFeed}) and is
 * listed only when that ledger cannot serve it.
 */
final class MountLedger {
    private final MEStorage storage;
    private final CellBinding cell;
    private final SubnetFeed feed;
    private final Object2LongOpenHashMap<AEKey> rows = new Object2LongOpenHashMap<>();
    private MountLedger next;
    private long pass;

    MountLedger(MEStorage storage, CellBinding cell) {
        this.storage = storage;
        this.cell = cell;
        this.feed = cell == null ? new SubnetFeed(storage) : null;
    }

    long pass() {
        return pass;
    }

    /** The subnet feed, or null for a tracked cell. */
    SubnetFeed feed() {
        return feed;
    }

    /** The ledger of the next occurrence of the same inventory, made in server tick {@code tick} when new. */
    MountLedger duplicate(long tick) {
        if (next == null) {
            next = new MountLedger(storage, CellBinding.bind(storage, tick));
        }
        return next;
    }

    /**
     * Brings the contribution up to date. Tracked cells that did not change cost O(1), changed ones
     * cost O(touched keys); a storage subnet costs what its own ledger's update costs plus O(keys it changed);
     * everything else (storage buses that are not served that way, unknown mounts) is listed and diffed.
     */
    void refresh(LedgerTotals totals, LedgerScratch scratch, long currentPass, boolean forceFull) {
        pass = currentPass;
        if (cell == null) {
            refreshPolled(totals, scratch, forceFull);
            return;
        }
        int mode = forceFull ? CellBinding.FULL : cell.mode(this, storage, scratch.tick());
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

    /** A mount without a tracked cell: served from a subnet's ledger, else listed. */
    private void refreshPolled(LedgerTotals totals, LedgerScratch scratch, boolean forceFull) {
        int applied = feed.update(rows, totals, scratch, forceFull);
        if (applied == SubnetFeed.RELIST) {
            relist(totals, scratch);
            diag(Diag.Counter.LEDGER_POLLED_MOUNTS, 1);
        } else if (applied == SubnetFeed.COMPOSITE) {
            diag(Diag.Counter.LEDGER_POLLED_MOUNTS, 1);
        } else if (applied == 0) {
            diag(Diag.Counter.LEDGER_SUBNET_SKIPS, 1);
        } else {
            diag(Diag.Counter.LEDGER_SUBNET_JOURNALS, 1);
            diag(Diag.Counter.LEDGER_SUBNET_KEYS, applied);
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
            totals.replace(row.getKey(), row.getLongValue(), 0L);
        }
        rows.clear();
        if (cell != null) {
            cell.unbind(this, totals);
        } else {
            feed.forget(totals);
        }
        if (next != null) {
            next.withdraw(totals);
            next = null;
        }
    }

    /**
     * Lists the mount into the ledger's reused counter, emptied down to its sub-maps ({@link LedgerScratch#listing});
     * {@code removeZeros} then drops zero rows and the sub-maps they leave empty, so the merge walks this listing's
     * keys only. Zero rows are no stock to the merge either way.
     */
    private void relist(LedgerTotals totals, LedgerScratch scratch) {
        KeyCounter listing = scratch.listing();
        storage.getAvailableStacks(listing);
        listing.removeZeros();
        ListingDelta.refresh(listing, rows, totals);
    }

    private static void diag(Diag.Counter counter, long amount) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(counter, amount);
        }
    }
}
