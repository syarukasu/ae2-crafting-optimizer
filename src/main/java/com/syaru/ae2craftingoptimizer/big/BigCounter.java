package com.syaru.ae2craftingoptimizer.big;

import appeng.api.config.FuzzyMode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/**
 * A {@link KeyCounter} with exact amounts. The keys live in a real KeyCounter as well, so presence and
 * the order of fuzzy lookups are exactly AE2's; the amounts are BigInteger.
 */
public final class BigCounter {
    private final Object2ObjectLinkedOpenHashMap<AEKey, BigInteger> values = new Object2ObjectLinkedOpenHashMap<>();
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

    public boolean noFuzzy(AEKey key) {
        return keys.findFuzzy(key, FuzzyMode.IGNORE_ALL).isEmpty();
    }

    public Iterable<Object2ObjectMap.Entry<AEKey, BigInteger>> entries() {
        return values.object2ObjectEntrySet();
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    /** Whether any amount ever stored here was outside the long range. */
    public boolean wide() {
        return wide;
    }
}
