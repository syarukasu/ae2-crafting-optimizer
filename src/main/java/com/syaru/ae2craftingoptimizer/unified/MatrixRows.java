package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.mixin.KeyCounterAccessor;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;

/**
 * Private inputs for a synchronous, pre-cache ExtendedAE matrix. Its removeZeros unlinks each
 * empty variant table after filling the grid. The unordered table contains no primary-key state,
 * so plain items can share the empty allocation. Never reuse a refused or split row.
 */
final class MatrixRows {
    private final KeyCounter[] counters;
    private final Row<?>[] rows;

    MatrixRows(int count) {
        counters = new KeyCounter[count];
        rows = new Row<?>[count];
        for (int i = 0; i < count; i++) {
            create(i);
        }
    }

    private void create(int index) {
        KeyCounter counter = new KeyCounter();
        counters[index] = counter;
        rows[index] = row(counter);
    }

    private static Row<?> row(Object counter) {
        return counter instanceof KeyCounterAccessor access ? new Row<>(access.aco$lists()) : null;
    }

    /** The slots the rows serve. */
    int size() {
        return rows.length;
    }

    boolean supported() {
        return rows.length > 0 && rows[0] != null;
    }

    void begin() {
        for (Row<?> row : rows) {
            row.begin();
        }
    }

    void add(int slot, AEKey key, long amount) {
        rows[slot].add(counters[slot], key, amount);
    }

    KeyCounter[] counters() {
        return counters;
    }

    /** Capture the bucket's type without referring to AE2's package-private VariantCounter. */
    static final class Row<T> {
        private final Reference2ObjectMap<Object, T> list;
        private AEKey previous;
        private T bucket;
        private boolean started;

        Row(Reference2ObjectMap<Object, T> list) {
            this.list = list;
        }

        void begin() {
            started = false;
            if (!list.isEmpty()) {
                list.clear();
                forget();
            }
        }

        void add(KeyCounter counter, AEKey key, long amount) {
            if (started || amount <= 0L) {
                forget();
                counter.add(key, amount);
            } else {
                first(counter, key, amount);
            }
            started = true;
        }

        private void first(KeyCounter counter, AEKey key, long amount) {
            Object primary = key.getPrimaryKey();
            if (bucket != null && compatible(key)) {
                list.put(primary, bucket);
                counter.set(key, amount);
                previous = key;
                return;
            }
            counter.add(key, amount);
            previous = key;
            bucket = list.get(primary);
        }

        private boolean compatible(AEKey key) {
            return previous == key || ordinary(previous) && ordinary(key);
        }

        private static boolean ordinary(AEKey key) {
            return key instanceof AEItemKey && key.getFuzzySearchMaxValue() <= 0;
        }

        private void forget() {
            previous = null;
            bucket = null;
        }
    }
}
