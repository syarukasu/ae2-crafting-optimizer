package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * One copy of a slow-lane push's inputs as {@link InputResolver} chose them: what each input slot takes
 * (as AE2's per-slot {@link KeyCounter}s would hold it), the same summed per key for a bulk push
 * ({@link CopyInputs}), and the container items the copy leaves (buckets, tools), awaited back.
 */
final class Resolution {
    private final ObjectArrayList<AEKey> keys = new ObjectArrayList<>();
    private final LongArrayList amounts = new LongArrayList();
    private final IntArrayList slots = new IntArrayList();
    private final KeyCounter containers = new KeyCounter();
    private final CopyInputs merged = new CopyInputs();
    private int current;

    /** Starts a copy. */
    void begin() {
        keys.clear();
        amounts.clear();
        slots.clear();
        containers.clear();
        merged.clear();
    }

    /** The input slot the next {@link #take}s fill. */
    void slot(int slot) {
        current = slot;
    }

    /** The current slot takes {@code amount} of {@code key}. */
    void take(AEKey key, long amount) {
        keys.add(key);
        amounts.add(amount);
        slots.add(current);
        merged.add(key, amount);
    }

    /** Whether a slot takes more than one key: the copies after it may choose otherwise. */
    boolean split() {
        for (int i = 1; i < slots.size(); i++) {
            if (slots.getInt(i) == slots.getInt(i - 1)) {
                return true;
            }
        }
        return false;
    }

    /** The copy leaves {@code amount} of container item {@code key}. */
    void container(AEKey key, long amount) {
        containers.add(key, amount);
    }

    CopyInputs merged() {
        return merged;
    }

    KeyCounter containers() {
        return containers;
    }

    /** AE2's pattern power of one copy: each taken amount over its key's amount per operation. */
    double power() {
        double power = 0;
        for (int i = 0; i < keys.size(); i++) {
            power += (double) amounts.getLong(i) / keys.get(i).getAmountPerOperation();
        }
        return power;
    }

    /** A fresh copy of AE2's per-slot inputs of {@code slotCount} slots, for a provider's own push (it may keep it). */
    KeyCounter[] counters(int slotCount) {
        KeyCounter[] counters = new KeyCounter[slotCount];
        for (int slot = 0; slot < slotCount; slot++) {
            counters[slot] = new KeyCounter();
        }
        for (int i = 0; i < keys.size(); i++) {
            counters[slots.getInt(i)].add(keys.get(i), amounts.getLong(i));
        }
        return counters;
    }
}
