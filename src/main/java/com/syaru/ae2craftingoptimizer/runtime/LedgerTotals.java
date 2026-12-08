package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Map;

/**
 * Exact network totals per key: a primitive {@code long} for every key whose true sum fits, a
 * {@link BigInteger} only for the rare sums beyond 64 bits, and one dirty bit per key changed since
 * the last flush. Published values are {@code min(true sum, Long.MAX_VALUE)}; sums of 0 or less are
 * absent from the cached inventory.
 */
final class LedgerTotals {
    private final KeyIndex index = new KeyIndex();
    private final Int2ObjectOpenHashMap<BigInteger> overflow = new Int2ObjectOpenHashMap<>();
    private long[] amounts = new long[256];
    private long[] dirty = new long[4];

    /** Adds {@code delta} to the true sum of {@code key}. */
    void add(AEKey key, long delta) {
        if (delta == 0) {
            return;
        }
        int id = slot(key);
        BigInteger big = overflow.get(id);
        long before = amounts[id];
        long after = before + delta;
        if (big != null || ((before ^ after) & (delta ^ after)) < 0) {
            settleBig(id, (big == null ? BigInteger.valueOf(before) : big).add(BigInteger.valueOf(delta)));
        } else {
            amounts[id] = after;
        }
        dirty[id >>> 6] |= 1L << id;
    }

    /** Adds a BigInteger {@code delta} (the excess of rows beyond 64 bits) to the true sum of {@code key}. */
    void addBig(AEKey key, BigInteger delta) {
        if (delta.signum() == 0) {
            return;
        }
        int id = slot(key);
        settleBig(id, truth(id).add(delta));
        dirty[id >>> 6] |= 1L << id;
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
        BigInteger big = overflow.get(id);
        return big == null ? BigInteger.valueOf(amounts[id]) : big;
    }

    /** Marks {@code key} for comparison with the published value at the next flush. */
    void touch(AEKey key) {
        int id = slot(key);
        dirty[id >>> 6] |= 1L << id;
    }

    private int slot(AEKey key) {
        int id = index.id(key);
        if (id >= amounts.length) {
            amounts = Arrays.copyOf(amounts, Math.max(id + 1, amounts.length * 2));
            dirty = Arrays.copyOf(dirty, (amounts.length + 63) >>> 6);
        }
        return id;
    }

    /** Forgets every total; keys that were published stay dirty so the next flush can withdraw them. */
    void reset() {
        for (int id = 0; id < index.size(); id++) {
            if (amounts[id] != 0 || overflow.containsKey(id)) {
                dirty[id >>> 6] |= 1L << id;
            }
        }
        Arrays.fill(amounts, 0L);
        overflow.clear();
    }

    /** The clamped value AE2 consumers see. */
    long published(AEKey key) {
        int id = index.peek(key);
        return id < 0 ? 0 : published(id);
    }

    /**
     * Publishes every dirty key whose clamped value differs from the cached inventory, in two phases
     * like AE2: keys that are present first, withdrawn keys second; each key is notified once.
     */
    void flush(LedgerHost host) {
        publishPhase(host, false);
        publishPhase(host, true);
        Arrays.fill(dirty, 0L);
    }

    private void publishPhase(LedgerHost host, boolean withdrawn) {
        for (int word = 0; word < dirty.length; word++) {
            long bits = dirty[word];
            while (bits != 0) {
                int id = word << 6 | Long.numberOfTrailingZeros(bits);
                bits &= bits - 1;
                long value = published(id);
                if (value == 0 == withdrawn) {
                    publishOne(host, index.key(id), value);
                }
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
        BigInteger big = overflow.get(id);
        if (big == null) {
            return Math.max(0L, amounts[id]);
        }
        return big.signum() <= 0 ? 0L : Long.MAX_VALUE;
    }

    private void settleBig(int id, BigInteger sum) {
        if (sum.bitLength() < 64) {
            overflow.remove(id);
            amounts[id] = sum.longValue();
        } else {
            overflow.put(id, sum);
        }
    }
}
