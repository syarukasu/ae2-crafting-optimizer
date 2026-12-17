package com.syaru.ae2craftingoptimizer.big;

import appeng.api.config.FuzzyMode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.AbstractObject2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.function.Predicate;

/**
 * A {@link KeyCounter} with exact amounts. The keys live in a real KeyCounter as well, so presence and
 * the order of fuzzy lookups are exactly AE2's; the amounts are BigInteger.
 */
public final class BigCounter {
    private final Object2ObjectOpenHashMap<AEKey, BigInteger> values = new Object2ObjectOpenHashMap<>();
    private final KeyCounter keys = new KeyCounter();
    private boolean wide;

    public BigInteger get(AEKey key) {
        BigInteger value = values.get(key);
        return value == null ? BigInteger.ZERO : value;
    }

    /** {@code KeyCounter.set}: the key is present afterwards, even with zero. */
    public void set(AEKey key, BigInteger value) {
        values.put(key, value);
        keys.set(key, value.signum());
        if (Guard.outside(value)) {
            wide = true;
        }
    }

    public void add(AEKey key, BigInteger delta) {
        set(key, get(key).add(delta));
    }

    /** {@code KeyCounter.findFuzzy(key, IGNORE_ALL)}, as keys, in AE2's order. */
    public ObjectArrayList<AEKey> fuzzy(AEKey key) {
        ObjectArrayList<AEKey> found = new ObjectArrayList<>();
        for (Object2LongMap.Entry<AEKey> entry : keys.findFuzzy(key, FuzzyMode.IGNORE_ALL)) {
            found.add(entry.getKey());
        }
        return found;
    }

    /**
     * Whether a key of {@code key}'s family other than {@code except} passes {@code filter}: every key
     * present counts, zero amounts included, as AE2's fuzzy lookup lists them.
     */
    boolean anyOther(AEKey key, AEKey except, Predicate<AEKey> filter) {
        for (Object2LongMap.Entry<AEKey> entry : keys.findFuzzy(key, FuzzyMode.IGNORE_ALL)) {
            if (!entry.getKey().equals(except) && filter.test(entry.getKey())) {
                return true;
            }
        }
        return false;
    }

    /** Whether a key of {@code key}'s family holds an amount beyond a long. */
    boolean wideFamily(AEKey key) {
        if (!wide) {
            return false;
        }
        for (Object2LongMap.Entry<AEKey> entry : keys.findFuzzy(key, FuzzyMode.IGNORE_ALL)) {
            if (Guard.outside(get(entry.getKey()))) {
                return true;
            }
        }
        return false;
    }

    public boolean noFuzzy(AEKey key) {
        return keys.findFuzzy(key, FuzzyMode.IGNORE_ALL).isEmpty();
    }

    /**
     * The entries in the order AE2's {@code KeyCounter} iterates them (by primary key, then by the
     * variant map's slots), not in insertion order: the order deltas are applied in decides which
     * variant a later fuzzy lookup meets first.
     */
    public ObjectArrayList<Object2ObjectMap.Entry<AEKey, BigInteger>> entries() {
        ObjectArrayList<Object2ObjectMap.Entry<AEKey, BigInteger>> entries = new ObjectArrayList<>(values.size());
        for (Object2LongMap.Entry<AEKey> entry : keys) {
            entries.add(new AbstractObject2ObjectMap.BasicEntry<>(entry.getKey(), values.get(entry.getKey())));
        }
        return entries;
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    /** Whether any amount ever stored here was outside the long range. */
    public boolean wide() {
        return wide;
    }
}
