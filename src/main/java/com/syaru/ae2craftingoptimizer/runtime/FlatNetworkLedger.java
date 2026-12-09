package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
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
 * and are resynchronised in the same update.</p>
 *
 * <p>The totals are exact: rows of a single infinity cell beyond {@code Long.MAX_VALUE} add their
 * excess as a BigInteger. With {@code -Daco.diag=true} they are compared, for every key, with a sum
 * computed independently from the raw cell rows ({@link LedgerTruth}).</p>
 */
public final class FlatNetworkLedger {
    private static final int RECONCILE_PERIOD = 100;

    private final LedgerTotals totals = new LedgerTotals();
    private final Reference2ObjectOpenHashMap<MEStorage, MountLedger> mounts = new Reference2ObjectOpenHashMap<>();
    private final LedgerScratch scratch = new LedgerScratch();
    private long pass;
    private int mountGeneration;
    private final LedgerClock clock = new LedgerClock();

    /** Returns false when AE2's own update must run (re-entrant use, foreign mixins); the ledger then resets. */
    public boolean update(LedgerHost host, long tick) {
        if (!(host.aco$storage() instanceof MountTable table) || !usable(host, table)) {
            pass = 0;
            clock.changedAll();
            return false;
        }
        if (pass == 0) {
            reset(host);
        }
        pass++;
        refreshMounts(table, startResync(tick));
        totals.flush(host, clock);
        if (AcoFlags.ENABLE_DIAG && pass % RECONCILE_PERIOD == 0) {
            Diag.add(Diag.Counter.LEDGER_RECONCILE_ERRORS, reconcile(host));
            Diag.add(Diag.Counter.LEDGER_BIGINT_ERRORS, totals.mismatches(LedgerTruth.of(table)));
        }
        return true;
    }

    private static boolean usable(LedgerHost host, MountTable table) {
        return !table.aco$mountsInUse() && !ForeignMixins.ledgerVetoed(host.getClass())
                && !ForeignMixins.ledgerVetoed(table.getClass());
    }

    private boolean startResync(long tick) {
        if (!clock.resyncDue(tick)) {
            return false;
        }
        countDiag(Diag.Counter.LEDGER_PERIODIC_RESYNCS, 1);
        return true;
    }

    private void refreshMounts(MountTable table, boolean resync) {
        for (List<MEStorage> priority : table.aco$mounts().values()) {
            for (MEStorage mount : priority) {
                occurrence(mount).refresh(totals, scratch, pass, resync);
            }
        }
        if (table.aco$mountGeneration() != mountGeneration) {
            mountGeneration = table.aco$mountGeneration();
            withdrawUnmounted();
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

    /** Every key may have changed: AE2's own update runs. */
    public void changedAll() {
        clock.changedAll();
    }

    /** AE2's own update ran or must run next; the next ledger update starts from scratch. */
    public void invalidate() {
        pass = 0;
    }

    /** The ledger of the first occurrence of {@code storage} not yet refreshed in this pass. */
    private MountLedger occurrence(MEStorage storage) {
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

    private void withdrawUnmounted() {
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
        mountGeneration = Integer.MIN_VALUE;
        clock.restart();
    }

    /** Diagnostics: compares the cached inventory with a full AE2 listing; returns the mismatching keys. */
    private long reconcile(LedgerHost host) {
        KeyCounter fresh = new KeyCounter();
        host.aco$storage().getAvailableStacks(fresh);
        KeyCounter cached = host.aco$cachedStacks();
        long errors = 0;
        for (Object2LongMap.Entry<AEKey> entry : fresh) {
            errors += cached.get(entry.getKey()) == expected(entry) ? 0 : 1;
        }
        for (Object2LongMap.Entry<AEKey> entry : cached) {
            errors += fresh.get(entry.getKey()) == 0 && entry.getLongValue() != 0 ? 1 : 0;
        }
        return errors;
    }

    /** AE2 wraps sums beyond Long.MAX_VALUE; the ledger saturates them, so such rows compare to its total. */
    private long expected(Object2LongMap.Entry<AEKey> listed) {
        return listed.getLongValue() < 0 ? totals.published(listed.getKey()) : listed.getLongValue();
    }

    private static void countDiag(Diag.Counter counter, long amount) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(counter, amount);
        }
    }
}
