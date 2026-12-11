package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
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
    private final KeyIndex index = new KeyIndex();
    private final BigCountTable surplus = new BigCountTable(256);
    private final BigCountTable deficit = new BigCountTable();
    private int[] drained = new int[64];
    private int drainedCount;

    /** Adds {@code delta} to the true sum of {@code key}. */
    void add(AEKey key, long delta) {
        if (delta == 0) {
            return;
        }
        int id = index.id(key);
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
        int id = index.id(key);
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
        int id = index.peek(key);
        if (id < 0) {
            return 0L;
        }
        return deficit.isZero(id) ? surplus.getLongClamped(id) : -deficit.getLongClamped(id);
    }

    /** The part of the true sum of {@code key} beyond {@link #exactClamped}, or null when it fits in 64 bits. */
    BigInteger beyondLong(AEKey key) {
        int id = index.peek(key);
        if (id < 0 || !surplus.isOverflow(id) && !deficit.isOverflow(id)) {
            return null;
        }
        return truth(id).subtract(BigInteger.valueOf(exactClamped(key)));
    }

    /** Visits every key whose true sum is not 0. */
    void forEachKey(Consumer<AEKey> visitor) {
        surplus.forEachNonZero(id -> visitor.accept(index.key(id)));
        deficit.forEachNonZero(id -> visitor.accept(index.key(id)));
    }

    /** Diagnostics: keys whose exact sum differs from {@code expected} (absent means 0). */
    long mismatches(Map<AEKey, BigInteger> expected) {
        long errors = 0;
        for (int id = 0; id < index.size(); id++) {
            errors += truth(id).equals(expected.getOrDefault(index.key(id), BigInteger.ZERO)) ? 0 : 1;
        }
        for (Map.Entry<AEKey, BigInteger> row : expected.entrySet()) {
            errors += index.peek(row.getKey()) < 0 && row.getValue().signum() != 0 ? 1 : 0;
        }
        return errors;
    }

    private BigInteger truth(int id) {
        return surplus.getBig(id).subtract(deficit.getBig(id));
    }

    /** Marks {@code key} for comparison with the published value at the next flush. */
    void touch(AEKey key) {
        surplus.markDirty(index.id(key));
    }

    /** Forgets every total; keys that were published stay dirty so the next flush can withdraw them. */
    void reset() {
        surplus.clearAll();
        deficit.clearAll();
        deficit.drainDirty(id -> { });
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
        int id = index.peek(key);
        return id < 0 ? 0 : published(id);
    }

    /**
     * Publishes every dirty key whose clamped value differs from the cached inventory, in two phases
     * like AE2: keys that are present first, withdrawn keys second; each key is notified once. Every
     * dirty key (its true sum changed, published or not) moves its version in {@code clock} and enters
     * {@code journal}, so the storage buses of other grids that read this ledger see a sum beyond
     * {@code Long.MAX_VALUE} change while its published value stays saturated.
     */
    void flush(LedgerHost host, LedgerClock clock, KeyJournal journal) {
        drainedCount = 0;
        surplus.drainDirty(this::collect);
        deficit.drainDirty(id -> { });
        for (int i = 0; i < drainedCount; i++) {
            AEKey key = index.key(drained[i]);
            clock.changed(KeyIndex.GLOBAL.id(key));
            journal.onMutation(key);
        }
        publishPhase(host, false);
        publishPhase(host, true);
    }

    private void collect(int id) {
        if (drainedCount == drained.length) {
            drained = Arrays.copyOf(drained, drainedCount * 2);
        }
        drained[drainedCount++] = id;
    }

    private void publishPhase(LedgerHost host, boolean withdrawn) {
        for (int i = 0; i < drainedCount; i++) {
            int id = drained[i];
            long value = published(id);
            if (value == 0 == withdrawn) {
                publishOne(host, index.key(id), value);
            }
        }
    }
    private static void publishOne(LedgerHost host, AEKey key, long value) {
        Object2LongMap<AEKey> previous = host.aco$cachedAmounts();
        if (previous.getLong(key) == value) {
            return;
        }
        KeyCounter stacks = host.aco$cachedStacks();
        if (value == 0) {
            stacks.remove(key);
            previous.removeLong(key);
        } else {
            stacks.set(key, value);
            previous.put(key, value);
        }
        host.aco$post(key, value);
    }

    private long published(int id) {
        return deficit.isZero(id) ? surplus.getLongClamped(id) : 0L;
    }
}
