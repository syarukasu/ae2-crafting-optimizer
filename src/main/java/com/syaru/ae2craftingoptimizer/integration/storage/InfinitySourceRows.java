package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.AbstractObject2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.NoSuchElementException;

/** Owner-maintained, native-order projection. The stored AEKey is still queried at delivery time. */
final class InfinitySourceRows {
    static final boolean ENABLED = Boolean.getBoolean("aco.measure.infinitySourceRows");
    private static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final byte WIDE = 1, POSITIVE = 2, NATIVE = 3;
    private final AEKey[] keys;
    private final BigInteger[] exact;
    private final int[] slots;
    private final long[] quantity;
    private final byte[] kind;
    private final Reference2IntOpenHashMap<Object> byKey;
    private final Reference2IntOpenHashMap<Object> byPriorAmount;
    private final int[] nextAmount;
    private final int[] previousAmount;
    private final int capacity;

    private InfinitySourceRows(int count, int capacity) {
        keys = new AEKey[count];
        exact = new BigInteger[count];
        slots = new int[count];
        quantity = new long[count];
        kind = new byte[count];
        byKey = new Reference2IntOpenHashMap<>(count);
        byPriorAmount = new Reference2IntOpenHashMap<>(count);
        byKey.defaultReturnValue(-1);
        byPriorAmount.defaultReturnValue(-1);
        nextAmount = new int[count];
        previousAmount = new int[count];
        Arrays.fill(nextAmount, -1);
        Arrays.fill(previousAmount, -1);
        this.capacity = capacity;
    }

    static InfinitySourceRows capture(Object[] nativeKeys, Object[] values, int capacity, int count) {
        if (nativeKeys.length != capacity + 1 || values.length != nativeKeys.length || count > capacity) return null;
        var result = new InfinitySourceRows(count, capacity);
        int index = 0;
        for (int pos = capacity - 1; pos >= 0 && index < count; pos--) {
            if (nativeKeys[pos] == null) continue;
            if (!(nativeKeys[pos] instanceof AEKey key) || !(values[pos] instanceof BigInteger amount)
                    || amount.getClass() != BigInteger.class) return null;
            result.keys[index] = key;
            result.slots[index] = pos;
            result.byKey.put(key, index);
            result.assign(index++, amount);
        }
        return index == count ? result : null;
    }

    private void assign(int index, BigInteger amount) {
        exact[index] = amount;
        int head = byPriorAmount.put(amount, index);
        nextAmount[index] = head;
        previousAmount[index] = -1;
        if (head >= 0) previousAmount[head] = index;
        AEKey key = keys[index];
        if (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class && !VerifiedChemicalKey.matches(key)) {
            kind[index] = NATIVE;
        } else if (amount.compareTo(MAX) > 0) {
            kind[index] = WIDE;
        } else if (amount.signum() > 0) {
            kind[index] = POSITIVE;
            quantity[index] = amount.longValue();
        } else {
            kind[index] = NATIVE;
        }
    }

    boolean updated(Object incoming, Object before, Object after, Object[] nativeKeys, Object[] values) {
        if (before == after) return true;
        if (!(after instanceof BigInteger amount) || amount.getClass() != BigInteger.class) return false;
        int index = byKey.getInt(incoming);
        // An equal, distinct incoming key does not replace the resident representative. Check the
        // completed native write by slot/value identity without a second call to its hash or equals.
        if (index < 0) {
            index = byPriorAmount.getInt(before);
            while (index >= 0 && values[slots[index]] != after) index = nextAmount[index];
        }
        if (index < 0 || exact[index] != before || nativeKeys[slots[index]] != keys[index]
                || values[slots[index]] != after) return false;
        int previous = previousAmount[index], next = nextAmount[index];
        if (previous >= 0) nextAmount[previous] = next;
        else if (next >= 0) byPriorAmount.put(before, next);
        else byPriorAmount.removeInt(before);
        if (next >= 0) previousAmount[next] = previous;
        assign(index, amount);
        return true;
    }

    ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> listing(InfinityStockOwnerMap<?, ?> owner,
            KeyCounter target, NativeStockCounterAccess access) {
        return new ObjectIterator<>() {
            private final Row row = new Row();
            private int index;
            private boolean ready;
            private ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> suffix;

            @Override public boolean hasNext() {
                if (ready) return true;
                while (index < keys.length) {
                    if (owner.sourceRows() != InfinitySourceRows.this) {
                        if (suffix == null) {
                            int position = index == 0 ? capacity : slots[index - 1];
                            suffix = new ExtendedAePlusStockIterator(
                                    owner.nativeSourceSuffix(position, keys.length - index), access);
                        }
                        return suffix.hasNext();
                    }
                    int current = index++;
                    AEKey key = keys[current];
                    if (kind[current] == WIDE) {
                        target.set(key, Long.MAX_VALUE);
                    } else if (kind[current] == POSITIVE) {
                        long amount = quantity[current];
                        if (!access.aco$tryAddPositiveStoredAmount(key, amount)) {
                            long prior = target.get(key);
                            if (prior != Long.MAX_VALUE) {
                                long combined = prior + amount;
                                if (combined < 0 || combined < prior) target.set(key, Long.MAX_VALUE);
                                else target.add(key, amount);
                            }
                        }
                    } else {
                        row.read(key, exact[current]);
                        ready = true;
                        return true;
                    }
                }
                return false;
            }

            @Override public Object2ObjectMap.Entry<AEKey, BigInteger> next() {
                if (!hasNext()) throw new NoSuchElementException();
                if (suffix != null) return suffix.next();
                ready = false;
                return row;
            }
        };
    }

    static final class Row extends AbstractObject2ObjectMap.BasicEntry<AEKey, BigInteger> {
        void read(Object stored, Object amount) { key = (AEKey) stored; value = (BigInteger) amount; }
    }
}
