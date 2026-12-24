package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Exact network totals per key on the v3 core's {@link BigCountTable} (M3, shared with every other
 * layer): a sum is {@code surplus - deficit}, two unsigned tables of which at most one is non-zero per
 * key, so the transient negative sums of v2's bookkeeping stay exact. A {@code long} slot serves every
 * sum that fits, a BigInteger only the rare sums beyond 64 bits, and the surplus table's dirty bits
 * mark the keys changed since the last flush. Published values are {@code min(sum, Long.MAX_VALUE)};
 * sums of 0 or less are absent from the cached inventory.
 */
final class LedgerTotals {
    private final KeyIndex<AEKey> index = new KeyIndex<>();
    private final BigCountTable surplus = new BigCountTable(256);
    private final BigCountTable deficit = new BigCountTable();
    private final DrainedIds drained = new DrainedIds();
    /** Dense local ids and server ids are permanent. Zero is the unassigned sentinel. */
    private int[] globalIds = new int[0];

    /** Adds {@code delta} to the true sum of {@code key}. */
    void add(AEKey key, long delta) {
        if (delta == 0) {
            return;
        }
        int id = index.idOf(key);
        if (delta > 0) {
            surplus.addLong(id, delta - deficit.subtractUpToLong(id, delta));
        } else if (delta == Long.MIN_VALUE) {
            addBig(key, BigInteger.valueOf(delta));
        } else {
            deficit.addLong(id, -delta - surplus.subtractUpToLong(id, -delta));
        }
        surplus.markDirty(id);
    }

    /** Adds a BigInteger {@code delta} (the excess of rows beyond 64 bits) to the true sum of {@code key}. */
    void addBig(AEKey key, BigInteger delta) {
        if (delta.signum() == 0) {
            return;
        }
        int id = index.idOf(key);
        if (delta.signum() > 0) {
            surplus.addBig(id, delta.subtract(deficit.subtractUpToBig(id, delta)));
        } else {
            BigInteger magnitude = delta.negate();
            deficit.addBig(id, magnitude.subtract(surplus.subtractUpToBig(id, magnitude)));
        }
        surplus.markDirty(id);
    }

    /**
     * Replaces a row of {@code before} by {@code after} in the true sum of {@code key}. The two moves are added
     * apart, so no difference of two rows is ever taken in 64 bits; a row of {@code Long.MIN_VALUE} (a wrapped
     * listing) is withdrawn as a BigInteger.
     */
    void replace(AEKey key, long before, long after) {
        add(key, after);
        if (before == Long.MIN_VALUE) {
            addBig(key, BigInteger.valueOf(before).negate());
        } else {
            add(key, -before);
        }
    }

    /** The true sum of {@code key} clamped to {@code [-Long.MAX_VALUE, Long.MAX_VALUE]}, without allocation. */
    long exactClamped(AEKey key) {
        int id = index.lookup(key);
        if (id < 0) {
            return 0L;
        }
        return deficit.isZero(id) ? surplus.getLongClamped(id) : -deficit.getLongClamped(id);
    }

    /** The part of the true sum of {@code key} beyond {@link #exactClamped}, or null when it fits in 64 bits. */
    BigInteger beyondLong(AEKey key) {
        int id = index.lookup(key);
        if (id < 0 || !surplus.isOverflow(id) && !deficit.isOverflow(id)) {
            return null;
        }
        return truth(id).subtract(BigInteger.valueOf(exactClamped(key)));
    }

    /** Visits every key whose true sum is not 0. */
    void forEachKey(Consumer<AEKey> visitor) {
        surplus.forEachNonZero(id -> visitor.accept(index.keyOf(id)));
        deficit.forEachNonZero(id -> visitor.accept(index.keyOf(id)));
    }

    /** Diagnostics: keys whose exact sum differs from {@code expected} (absent means 0). */
    long mismatches(Map<AEKey, BigInteger> expected) {
        long errors = 0;
        for (int id = 0; id < index.size(); id++) {
            errors += truth(id).equals(expected.getOrDefault(index.keyOf(id), BigInteger.ZERO)) ? 0 : 1;
        }
        for (Map.Entry<AEKey, BigInteger> row : expected.entrySet()) {
            errors += index.lookup(row.getKey()) < 0 && row.getValue().signum() != 0 ? 1 : 0;
        }
        return errors;
    }

    private BigInteger truth(int id) {
        return surplus.getBig(id).subtract(deficit.getBig(id));
    }

    /** Marks {@code key} for comparison with the published value at the next flush. */
    void touch(AEKey key) {
        surplus.markDirty(index.idOf(key));
    }

    /** Forgets every total; keys that were published stay dirty so the next flush can withdraw them. */
    void reset() {
        surplus.clearAll();
        deficit.clearAll();
        deficit.drainDirty(id -> { });
        drained.clear();
    }

    /**
     * The truth version: it moves with every change of a true sum (each change marks its key dirty in
     * the surplus table, which counts it), clamped or not, so a sum beyond {@code Long.MAX_VALUE} that
     * grows while its published value stays saturated still moves it.
     */
    long truthVersion() {
        return surplus.version() + deficit.version();
    }

    /** The clamped value AE2 consumers see. */
    long published(AEKey key) {
        int id = index.lookup(key);
        return id < 0 ? 0 : published(id);
    }

    /**
     * Publishes every dirty key whose clamped value differs from the cached inventory as AE2's
     * {@code updateCachedStacks} does: the whole cached inventory is brought up to date first, then the watchers
     * are notified, keys that are present first, withdrawn keys second, each changed key once. A watcher that reads
     * the whole inventory on its first notification of a tick (a level emitter with a fuzzy card or no filter) so
     * reads it complete. Every
     * dirty key (its true sum changed, published or not) moves its version in {@code clock} and enters
     * {@code journal}, so the storage buses of other grids that read this ledger see a sum beyond
     * {@code Long.MAX_VALUE} change while its published value stays saturated. The keys a pull carried
     * ({@link #carry}) are published here too, each once.
     */
    void flush(LedgerHost host, LedgerClock clock, KeyJournal journal) {
        drainChanged(clock, journal);
        drained.release();
        publish(host);
    }

    /**
     * Brings the clock and the journal up to date for a storage bus of another grid that reads this ledger
     * ({@link FlatNetworkLedger#pull}), as {@link #flush} does, but leaves the cached inventory and the watchers to
     * this grid's own next update: the changed keys are carried to it ({@link DrainedIds}). AE2 notifies a grid's
     * watchers only in that grid's own {@code updateCachedStacks}, once per tick, never while another grid reads it.
     */
    void carry(LedgerClock clock, KeyJournal journal) {
        drainChanged(clock, journal);
        drained.carry();
    }

    /** Drains the dirty keys after the carried ones: each moves its version and enters the journal. */
    private void drainChanged(LedgerClock clock, KeyJournal journal) {
        int from = drained.start();
        surplus.drainDirty(drained::add);
        deficit.drainDirty(id -> { });
        for (int i = from; i < drained.size(); i++) {
            int id = drained.get(i);
            AEKey key = index.keyOf(id);
            clock.changed(globalId(id, key));
            journal.onMutation(key);
        }
        drained.keepNew(from);
    }

    private int globalId(int id, AEKey key) {
        if (id >= globalIds.length) {
            globalIds = Arrays.copyOf(globalIds, Math.max(64, Math.max(id + 1, globalIds.length * 2)));
        }
        if (globalIds[id] == 0) {
            globalIds[id] = KeyIndex.GLOBAL.idOf(key) + 1;
        }
        return globalIds[id] - 1;
    }

    /**
     * Writes every changed key into the cached inventory, keeping the changed ones in the already consumed prefix of
     * {@code drained} (a withdrawn key as its complement), then notifies them in AE2's two orders.
     */
    private void publish(LedgerHost host) {
        int changed = 0;
        for (int i = 0; i < drained.size(); i++) {
            int id = drained.get(i);
            long value = published(id);
            if (Cached.write(host, index.keyOf(id), value)) {
                drained.set(changed++, value == 0L ? ~id : id);
            }
        }
        notifyChanged(host, changed);
    }

    /** Notifies the first {@code changed} keys of {@code drained}: present keys first, withdrawn keys second. */
    private void notifyChanged(LedgerHost host, int changed) {
        for (int i = 0; i < changed; i++) {
            int id = drained.get(i);
            if (id >= 0) {
                host.aco$post(index.keyOf(id), published(id));
            }
        }
        for (int i = 0; i < changed; i++) {
            int id = drained.get(i);
            if (id < 0) {
                host.aco$post(index.keyOf(~id), 0L);
            }
        }
    }

    private long published(int id) {
        return deficit.isZero(id) ? surplus.getLongClamped(id) : 0L;
    }

    /** A grid's cached inventory ({@code cachedAvailableStacks} and {@code cachedAvailableAmounts}), as the ledger writes it. */
    private static final class Cached {
        private Cached() {
        }

        /** Writes {@code value} of {@code key} into the cached inventory; whether it changed. */
        static boolean write(LedgerHost host, AEKey key, long value) {
            Object2LongMap<AEKey> previous = host.aco$cachedAmounts();
            long old = value == 0L ? previous.removeLong(key) : previous.put(key, value);
            if (old == value) {
                return false;
            }
            try {
                updateStack(host.aco$cachedStacks(), key, value);
            } catch (RuntimeException | Error failure) {
                if (old == 0L) {
                    previous.removeLong(key);
                } else {
                    previous.put(key, old);
                }
                throw failure;
            }
            return true;
        }

        private static void updateStack(KeyCounter stacks, AEKey key, long value) {
            if (value == 0) {
                stacks.remove(key);
            } else {
                stacks.set(key, value);
            }
        }
    }
}
