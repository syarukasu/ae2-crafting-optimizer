package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.List;

/**
 * M3: replaces {@code StorageService.updateCachedStacks} by a per-mount difference update.
 *
 * <p>Mounts are kept apart: tracked cells (infinity and basic cells) contribute through their change
 * journal and are never listed while unchanged; every other mount (storage buses and anything
 * unknown) is listed like AE2 does and only its difference reaches the totals. An inventory mounted
 * twice counts twice, as in AE2's listing. Mounting, unmounting and cell swaps change the mount table
 * and are resynchronised in the same update. A storage bus that shows another grid's network storage
 * reads that grid's ledger instead of listing it ({@link SubnetFeed}): the keys whose exact sum the
 * other ledger changed, whatever that grid mounts.</p>
 *
 * <p>The totals are exact: rows of a single infinity cell beyond {@code Long.MAX_VALUE} add their
 * excess as a BigInteger. With {@code -Daco.diag=true} they are compared, for every key, with a sum
 * computed independently from the raw cell rows ({@link LedgerTruth}).</p>
 */
public final class FlatNetworkLedger {
    private static final int RECONCILE_PERIOD = 100;
    /** Storage buses of other grids that read this ledger at once, beyond which the oldest reads in full. */
    private static final int GRID_READERS = 32;

    private final LedgerTotals totals = new LedgerTotals();
    private final Reference2ObjectOpenHashMap<MEStorage, MountLedger> mounts = new Reference2ObjectOpenHashMap<>();
    private final LedgerScratch scratch = new LedgerScratch();
    private final LedgerClock clock = new LedgerClock();
    private final LedgerPulse pulse = new LedgerPulse();
    private final KeyJournal journal = new KeyJournal(GRID_READERS);

    /** False when AE2's own update must run (mounts in use, foreign mixins, a cycle, an exception): the ledger
     *  resets and publishes nothing of this update, and its readers read in full. A re-entrant call closes a cycle. */
    public boolean update(LedgerHost host, long tick) {
        TickOrderProbe.ledgerUpdate(clock);
        if (pulse.updating()) {
            PullCascade.closeCycle(pulse.depth());
            return false;
        }
        pulse.begin(PullCascade.enter(tick));
        boolean served = false;
        try {
            served = updateNow(host, tick);
            return served;
        } finally {
            end(served, tick);
            PullCascade.exit();
        }
    }

    /** The update ended, normally or not: unless it served, nothing of it stays; on a cycle, the ledger rests. */
    private void end(boolean served, long tick) {
        boolean cyclic = PullCascade.cyclicAt(pulse.depth());
        pulse.end(PullCascade.stamp());
        if (cyclic) {
            pulse.onCycle(PullCascade.mountEpoch(), PullCascade.retryAt(tick));
            diag(Diag.Counter.LEDGER_SUBNET_CYCLES, 1);
        }
        if (cyclic || !served) {
            stop();
        }
    }

    /** Brings this ledger up to date, at most once per cascade, for a storage bus of another grid ({@link PullCascade}). */
    LedgerPull pull(LedgerHost host, long tick) {
        if (pulse.updating()) {
            PullCascade.closeCycle(pulse.depth());
            return LedgerPull.CYCLE;
        }
        if (pulse.served(PullCascade.stamp())) {
            return LedgerPull.FRESH;
        }
        if (PullCascade.tooDeep()) {
            return LedgerPull.TOO_DEEP;
        }
        return update(host, tick) ? LedgerPull.FRESH : LedgerPull.UNUSABLE;
    }

    long probedIn() {
        return clock.probedIn();
    }

    private boolean updateNow(LedgerHost host, long tick) {
        if (!(host.aco$storage() instanceof MountTable table) || !usable(host, table, tick)) {
            return false;
        }
        return listAndFlush(host, table, tick);
    }

    private boolean listAndFlush(LedgerHost host, MountTable table, long tick) {
        table.aco$bindLedgerHost(host);
        if (pulse.pass() == 0) {
            reset(host);
        }
        long pass = pulse.nextPass();
        refreshMounts(table, startResync(tick), pass);
        if (PullCascade.cyclicAt(pulse.depth())) {
            return false;
        }
        totals.flush(host, clock, journal);
        if (AcoFlags.ENABLE_DIAG && pass % RECONCILE_PERIOD == 0) {
            LedgerAudit.check(host, table, this);
        }
        return true;
    }

    /** AE2's own update runs instead: the next update starts from scratch and every reader reads in full. */
    private void stop() {
        pulse.invalidate();
        clock.changedAll();
        journal.requestFullSync();
    }

    private boolean usable(LedgerHost host, MountTable table, long tick) {
        return !table.aco$mountsInUse() && !pulse.cyclic(PullCascade.mountEpoch(), tick)
                && !ForeignMixins.ledgerVetoed(host.getClass()) && !ForeignMixins.ledgerVetoed(table.getClass());
    }

    private boolean startResync(long tick) {
        if (!clock.resyncDue(tick)) {
            return false;
        }
        diag(Diag.Counter.LEDGER_PERIODIC_RESYNCS, 1);
        return true;
    }

    /** Lists the mounts with the network storage marked in use, as AE2's own listing marks it. */
    private void refreshMounts(MountTable table, boolean resync, long pass) {
        table.aco$ledgerListing(pulse.depth());
        try {
            for (List<MEStorage> priority : table.aco$mounts().values()) {
                for (MEStorage mount : priority) {
                    occurrence(mount, pass).refresh(totals, scratch, pass, resync);
                }
            }
        } finally {
            table.aco$ledgerListing(0);
        }
        if (pulse.mountsMoved(table.aco$mountGeneration())) {
            withdrawUnmounted(pass);
        }
    }

    /**
     * The storage version. It is read from the ledger's exact totals ({@link LedgerTotals#truthVersion}, the
     * {@code BigCountTable} versions, moved by every true change including infinity rows beyond
     * {@code Long.MAX_VALUE}) and from every published change, the ledger's or AE2's own. It does not
     * depend on a watcher notification: a saturated {@code long} that does not change still moves it
     * when the truth behind it does. While the ledger is not in use (AE2's own update runs), the version
     * moves at every update, so a task waiting for materials never sleeps on a truth nobody tracks.
     */
    public long version() {
        return clock.version() + totals.truthVersion();
    }

    /**
     * The version of one key ({@link KeyIndex#GLOBAL} id): it moves when that key's published amount
     * changes (AE2's watcher update) or its true sum changes at a ledger update (an infinity row beyond
     * {@code Long.MAX_VALUE} that grows included), and when every key may have changed (the ledger
     * restarts or is not in use). Other keys never move it, so a task waiting for this key alone sleeps
     * through any traffic of other keys.
     */
    public long keyVersion(int keyId) {
        return clock.version(keyId);
    }

    /** {@code key}'s published amount changed. */
    public void changed(AEKey key) {
        clock.changed(KeyIndex.GLOBAL.id(key));
    }

    /** Every key may have changed: AE2's own update runs, and the readers of this ledger read it in full. */
    public void changedAll() {
        clock.changedAll();
        journal.requestFullSync();
    }

    /** AE2's own update ran or must run next; the next ledger update starts from scratch. */
    public void invalidate() {
        pulse.invalidate();
        journal.requestFullSync();
    }

    /** The keys whose true sum changed, per reader: a storage bus of another grid ({@link SubnetFeed}). */
    KeyJournal journal() {
        return journal;
    }

    /** The exact totals, as of the last update. */
    LedgerTotals totals() {
        return totals;
    }

    /** Diagnostics: the feed of the first occurrence of {@code mount}, or null when it is not a subnet mount. */
    SubnetFeed feedOf(MEStorage mount) {
        MountLedger ledger = mounts.get(mount);
        return ledger == null ? null : ledger.feed();
    }

    /** The ledger of the first occurrence of {@code storage} not yet refreshed in this pass. */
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

    private void withdrawUnmounted(long pass) {
        ObjectIterator<Reference2ObjectMap.Entry<MEStorage, MountLedger>> iterator =
                mounts.reference2ObjectEntrySet().fastIterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue().withdrawStale(totals, pass)) {
                iterator.remove();
            }
        }
    }

    private void reset(LedgerHost host) {
        for (MountLedger ledger : mounts.values()) {
            ledger.withdraw(totals);
        }
        mounts.clear();
        totals.reset();
        for (AEKey published : host.aco$cachedAmounts().keySet()) {
            totals.touch(published);
        }
        pulse.restart();
        clock.restart();
        journal.requestFullSync();
    }

    private static void diag(Diag.Counter counter, long amount) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(counter, amount);
        }
    }
}
