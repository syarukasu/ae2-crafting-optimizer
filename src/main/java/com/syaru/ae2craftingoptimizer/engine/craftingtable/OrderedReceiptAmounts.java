package com.syaru.ae2craftingoptimizer.engine.craftingtable;

import com.syaru.ae2craftingoptimizer.engine.FastCounter;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Exact totals in the first contributing receipt's native traversal order. */
final class OrderedReceiptAmounts<K> {
    private final Map<K, Row<K>> byKey = new HashMap<>();
    private final TreeMap<Long, Row<K>> byFirstContribution = new TreeMap<>();

    void apply(int receiptIndex, Map<K, BigInteger> amounts, boolean add) {
        long position = (long) receiptIndex << 32;
        for (var entry : amounts.entrySet()) {
            update(position++, entry.getKey(), entry.getValue(), add);
        }
    }

    private void update(long position, K key, BigInteger amount, boolean add) {
        var row = byKey.get(key);
        if (row == null) {
            if (!add) throw new IllegalStateException("missing receipt contribution");
            row = new Row<>();
            byKey.put(key, row);
        } else {
            byFirstContribution.remove(row.contributors.firstKey());
        }
        if (add) {
            if (row.contributors.putIfAbsent(position, key) != null) {
                throw new IllegalStateException("duplicate receipt contribution");
            }
            row.amount.add(amount);
        } else {
            if (row.contributors.remove(position) == null) {
                throw new IllegalStateException("missing receipt position");
            }
            row.amount.subtract(amount);
        }
        if (row.contributors.isEmpty()) {
            byKey.remove(key);
        } else {
            byFirstContribution.put(row.contributors.firstKey(), row);
        }
    }

    Map<K, BigInteger> orderedAmounts() {
        var result = new LinkedHashMap<K, BigInteger>(byKey.size());
        for (var row : byFirstContribution.values()) {
            result.put(row.contributors.firstEntry().getValue(), row.amount.value());
        }
        return result;
    }

    private static final class Row<K> {
        private final TreeMap<Long, K> contributors = new TreeMap<>();
        private final FastCounter amount = new FastCounter();
    }
}
