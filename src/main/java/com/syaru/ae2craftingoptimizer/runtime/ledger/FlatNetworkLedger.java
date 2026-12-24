package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;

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
 * computed independently from the raw cell rows ({@link LedgerAudit.Truth}).</p>
 */
public final class FlatNetworkLedger {
    private static final int RECONCILE_PERIOD = 100;
    /** Storage buses of other grids that read this ledger at once, beyond which the oldest reads in full. */
    private static final int GRID_READERS = 32;

    private final LedgerTotals totals = new LedgerTotals();
    private final LedgerScratch scratch = new LedgerScratch();
    private final LedgerClock clock = new LedgerClock();
    private final LedgerPulse pulse = new LedgerPulse();
    private final KeyJournal journal = new KeyJournal(GRID_READERS);

    /** False when AE2's own update must run (mounts in use, foreign mixins, a cycle, an exception): the ledger
     *  resets and publishes nothing of this update, and its readers read in full. A re-entrant call closes a cycle.
     *  This is the grid's own update: it writes the cached inventory and notifies the watchers, the changes
     *  pulls carried included ({@link #pull}). */
    public boolean update(LedgerHost host, long tick) {
        return run(host, tick, true);
    }

    /** An update, the grid's {@code own} or a pull of another grid's storage bus. */
    private boolean run(LedgerHost host, long tick, boolean own) {
        if (pulse.updating()) {
            PullCascade.closeCycle(pulse.depth());
            return false;
        }
        pulse.begin(PullCascade.enter(tick));
        boolean served = false;
        try {
            served = updateNow(host, tick, own);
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

    /**
     * Brings this ledger up to date, at most once per cascade, for a storage bus of another grid ({@link PullCascade}):
     * the exact totals, the clock and the journal that bus reads, but not this grid's cached inventory nor its
     * watchers. AE2's storage bus reads another grid's network storage without touching that grid's cache; the
     * changes are written and notified by this grid's own next update ({@link LedgerTotals#carry}), so its watchers
     * see one notification per key per own update, never one in the middle of another grid's.
     */
    Pull pull(LedgerHost host, long tick) {
        if (pulse.updating()) {
            PullCascade.closeCycle(pulse.depth());
            return Pull.CYCLE;
        }
        if (pulse.served(PullCascade.stamp())) {
            return Pull.FRESH;
        }
        if (PullCascade.tooDeep()) {
            return Pull.TOO_DEEP;
        }
        return run(host, tick, false) ? Pull.FRESH : Pull.UNUSABLE;
    }

    private boolean updateNow(LedgerHost host, long tick, boolean own) {
        if (!(host.aco$storage() instanceof LedgerHost.Mounts table) || !usable(host, table, tick)) {
            return false;
        }
        return listAndFlush(host, table, tick, own);
    }

    private boolean listAndFlush(LedgerHost host, LedgerHost.Mounts table, long tick, boolean own) {
        table.aco$bindLedgerHost(host);
        if (pulse.pass() == 0) {
            reset(host);
        }
        long pass = pulse.nextPass();
        scratch.at(tick);
        refreshMounts(table, startResync(tick), pass);
        if (PullCascade.cyclicAt(pulse.depth())) {
            return false;
        }
        settle(host, table, pass, own);
        return true;
    }

    /**
     * The grid's own update publishes and notifies (and, with diagnostics, audits the cached inventory); a pull only
     * carries the changes to it.
     */
    private void settle(LedgerHost host, LedgerHost.Mounts table, long pass, boolean own) {
        if (!own) {
            totals.carry(clock, journal);
            return;
        }
        totals.flush(host, clock, journal);
        if (AcoFlags.ENABLE_DIAG && pass % RECONCILE_PERIOD == 0) {
            LedgerAudit.check(host, table, this);
        }
    }

    /** AE2's own update runs instead: the next update starts from scratch and every reader reads in full. */
    private void stop() {
        pulse.invalidate();
        clock.changedAll();
        journal.requestFullSync();
    }

    private boolean usable(LedgerHost host, LedgerHost.Mounts table, long tick) {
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
    private void refreshMounts(LedgerHost.Mounts table, boolean resync, long pass) {
        boolean rebuild = scratch.rebuild(table, pulse.mountsMoved(table.aco$mountGeneration()));
        table.aco$ledgerListing(pulse.depth());
        try {
            if (rebuild) {
                scratch.indexMounts(table, totals, pass, resync);
            } else {
                scratch.refresh(totals, pass, resync);
            }
        } finally {
            table.aco$ledgerListing(0);
        }
        if (rebuild) {
            scratch.withdrawUnmounted(totals, pass);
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
        clock.changed(KeyIndex.GLOBAL.idOf(key));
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
        return scratch.feedOf(mount);
    }

    private void reset(LedgerHost host) {
        scratch.forgetMounts(totals);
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

    /** How a storage bus of another grid found the ledger it reads ({@link FlatNetworkLedger#pull}). */
    enum Pull {
        /** Up to date in the current cascade and not on a cycle: its totals may be read. */
        FRESH,
        /** Its update is running: the bus closes a cycle, and every update on the cycle falls back to AE2's own. */
        CYCLE,
        /** The chain of pulls is too deep: the bus is listed (a listing that comes back to a running ledger still closes a cycle). */
        TOO_DEEP,
        /** The ledger is not in use (AE2's own update runs, on a cycle or not): the bus is listed. */
        UNUSABLE
    }
}
