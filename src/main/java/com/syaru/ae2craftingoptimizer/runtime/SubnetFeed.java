package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;

/**
 * How a mount that shows another grid's network storage (a storage bus on the ME interface of a storage
 * subnet, also through filtering handlers and Crazy AE2 Addons' tracking wrapper, {@link SubnetPath}) brings
 * its rows up to date without listing the subnet: it reads the subnet grid's own ledger.
 *
 * <p>The feed never looks at the subnet's mounts. It brings the subnet's ledger up to date first, at most
 * once per cascade of updates ({@link FlatNetworkLedger#pull}), then applies the keys whose exact sum that
 * ledger changed since this feed last read it ({@link FlatNetworkLedger#journal}). A key's row is the
 * subnet's exact sum if the listing path lets the key through, else 0: the 64-bit part clamped to
 * {@code [-Long.MAX_VALUE, Long.MAX_VALUE]} as a row, the rest as an exact excess ({@link ExcessRows}). First
 * sight, another subnet, a changed filter or handler setting, a journal that cannot describe the change and
 * periodic resyncs read every key again from the subnet's ledger. A subnet whose ledger is not in use (a
 * grid on a cycle of storage buses included), a chain too deep and an edge that closes a cycle are listed as
 * before; a grid on a cycle falls back to AE2's own update whatever order the grids update in
 * ({@link PullCascade}).</p>
 */
final class SubnetFeed {
    /** The mount must be listed. A verdict of 0 or more counts the keys applied from the subnet's ledger. */
    static final int RELIST = -1;
    static final int COMPOSITE = -2;

    private final SubnetPath path;
    private final ExcessRows excess = new ExcessRows();
    /** The subnet's network storage on the listing path; null when not armed. */
    private MountTable table;
    /** The subnet's storage service, whose ledger this feed reads (subscribed to its journal while armed). */
    private LedgerHost host;

    SubnetFeed(MEStorage mount) {
        path = new SubnetPath(mount);
    }

    /**
     * Brings {@code rows} (this mount's contribution) and the totals up to date from the subnet's ledger.
     * Returns {@link #RELIST} when the mount must be listed instead (the feed then holds nothing beyond
     * {@code rows}), else the number of keys applied.
     */
    int update(Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals, LedgerScratch scratch, boolean resync) {
        if (!admit()) {
            if (path.cached() != null) {
                excess.withdraw(totals);
                path.cached().refresh(rows, totals, resync);
                return COMPOSITE;
            }
            forget(totals);
            return RELIST;
        }
        if (resync || !host.aco$ledger().journal().journalUsableBy(this)) {
            return seed(rows, totals, scratch);
        }
        return drain(rows, totals);
    }

    /**
     * Withdraws the excess, unsubscribes and disarms. The rows are the caller's: the listing that follows a
     * {@link #RELIST} replaces them, and a mount that leaves withdraws them itself.
     */
    void forget(LedgerTotals totals) {
        excess.withdraw(totals);
        release();
        table = null;
        host = null;
        path.clear();
    }

    /** Whether the last update was served from the subnet's ledger (diagnostics: {@link LedgerTruth}). */
    boolean armed() {
        return host != null;
    }

    MountTable table() {
        return table;
    }

    LedgerHost host() {
        return host;
    }

    boolean allows(AEKey key) {
        return path.allows(key);
    }

    /** Whether the subnet's ledger is up to date in this cascade and may be read. */
    private boolean admit() {
        resolve();
        if (host == null) {
            return false;
        }
        if (AcoFlags.ENABLE_DIAG) {
            TickOrderProbe.subnetRead(host.aco$ledger().probedIn());
        }
        return host.aco$ledger().pull(host, PullCascade.tick()) == LedgerPull.FRESH;
    }

    /** Follows the listing path; a new table or filter setting unsubscribes, so the next read is a full one. */
    private void resolve() {
        MountTable now = table == null ? null : path.find(false);
        if (now == null || now != table) {
            release();
            table = path.find(true);
        }
        follow(table == null ? null : table.aco$ledgerHost());
    }

    private void follow(LedgerHost subnet) {
        if (subnet != host) {
            release();
            host = subnet;
        }
    }

    private void release() {
        if (host != null) {
            host.aco$ledger().journal().release(this);
        }
    }

    /** Reads every key the subnet holds or the rows hold again, then subscribes to the subnet's journal. */
    private int seed(Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals, LedgerScratch scratch) {
        FlatNetworkLedger subnet = host.aco$ledger();
        Object2LongOpenHashMap<AEKey> keys = scratch.takeSpare();
        for (AEKey key : rows.keySet()) {
            keys.put(key, 0L);
        }
        subnet.totals().forEachKey(key -> keys.put(key, 0L));
        for (AEKey key : keys.keySet()) {
            apply(subnet.totals(), key, rows, totals);
        }
        int applied = keys.size();
        scratch.giveSpare(keys);
        subnet.journal().claim(this);
        diag(Diag.Counter.LEDGER_SUBNET_SEEDS, 1);
        return applied;
    }

    /** Applies the keys the subnet's ledger changed since this feed last read it. */
    private int drain(Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals) {
        FlatNetworkLedger subnet = host.aco$ledger();
        KeyJournal journal = subnet.journal();
        ObjectSet<AEKey> changed = journal.dirtyKeys(this);
        for (AEKey key : changed) {
            apply(subnet.totals(), key, rows, totals);
        }
        int applied = changed.size();
        journal.drained(this);
        return applied;
    }

    private void apply(LedgerTotals source, AEKey key, Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals) {
        boolean listed = path.allows(key);
        long now = listed ? source.exactClamped(key) : 0L;
        long before = now == 0 ? rows.removeLong(key) : rows.put(key, now);
        totals.replace(key, before, now);
        excess.settleExact(key, listed ? source.beyondLong(key) : null, totals);
    }

    private static void diag(Diag.Counter counter, long amount) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(counter, amount);
        }
    }
}
