package com.syaru.ae2craftingoptimizer.optimization;

import java.util.Arrays;

/** Short-lived zero-insert receipts. The caller must revalidate the returned live witness. */
public final class DirectionInsertCache<K, W> {
    private static final int CAPACITY = 8;
    private final Object[] keys = new Object[CAPACITY];
    private final Object[] witnesses = new Object[CAPACITY];
    private final long[] amounts = new long[CAPACITY];
    private final long[] rejectedGeneration = new long[CAPACITY];
    private long generation;
    private long observedTick = Long.MIN_VALUE;
    private int next;

    @SuppressWarnings("unchecked")
    public W get(K key, long amount, long tick) {
        if (tick != observedTick) return null;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == key && amounts[i] == amount && rejectedGeneration[i] == generation) {
                return (W) witnesses[i];
            }
        }
        return null;
    }

    public void remember(K key, long amount, long tick, W witness) {
        if (tick != observedTick) {
            invalidate();
            observedTick = tick;
        }
        keys[next] = key;
        amounts[next] = amount;
        witnesses[next] = witness;
        rejectedGeneration[next] = generation;
        next = (next + 1) & (CAPACITY - 1);
    }

    public void invalidate() {
        if (observedTick == Long.MIN_VALUE) return;
        observedTick = Long.MIN_VALUE;
        generation++;
        Arrays.fill(keys, null);
        Arrays.fill(witnesses, null);
        next = 0;
    }
}
