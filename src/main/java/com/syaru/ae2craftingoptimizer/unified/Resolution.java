package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.mixin.KeyCounterAccessor;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * One copy of a slow-lane push's inputs as {@link InputResolver} chose them: what each input slot takes
 * (as AE2's per-slot {@link KeyCounter}s would hold it), the same summed per key for a bulk push
 * ({@link CopyInputs}), and the container items the copy leaves (buckets, tools), awaited back and asked
 * of AE2 only for a choice that is pushed ({@link ContainerKeys}).
 */
final class Resolution {
    private final ObjectArrayList<AEKey> keys = new ObjectArrayList<>();
    private final LongArrayList amounts = new LongArrayList();
    private final IntArrayList slots = new IntArrayList();
    private final ContainerKeys containers = new ContainerKeys();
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
    void take(AEKey key, long amount, int id, int index) {
        row(key, amount);
        merged.add(key, amount, id, index);
    }

    /** AE2 adds a zero row for a present variant below one unit. It affects key order, never stock. */
    void row(AEKey key, long amount) {
        keys.add(key);
        amounts.add(amount);
        slots.add(current);
    }

    /** Whether a slot takes more than one key: the copies after it may choose otherwise. */
    boolean split() {
        // Called on a complete choice. Each covered slot has at least one positive row.
        if (slots.size() == current + 1) {
            return false;
        }
        int last = -1;
        for (int i = 0; i < slots.size(); i++) {
            if (amounts.getLong(i) == 0L) {
                continue;
            }
            if (slots.getInt(i) == last) {
                return true;
            }
            last = slots.getInt(i);
        }
        return false;
    }

    /** The copy takes {@code multiples} multiples of {@code template} for {@code input}: its container item, if any. */
    void container(IPatternDetails.IInput input, AEKey template, long multiples) {
        containers.taken(input, template, multiples);
    }

    /** The choice is about to be pushed: its container items are asked of AE2 now, once. */
    void resolveContainers() {
        containers.resolve();
    }

    CopyInputs merged() {
        return merged;
    }

    KeyCounter containers() {
        return containers.counter();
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
        return fill(counters);
    }

    /** Only for the synchronous matrix. A previous push may have refused or used different keys. */
    KeyCounter[] refill(KeyCounter[] scratch, int slotsNeeded) {
        if (scratch == null || scratch.length != slotsNeeded) {
            return counters(slotsNeeded);
        }
        for (KeyCounter slot : scratch) {
            if (!resetOwned(slot)) {
                return counters(slotsNeeded);
            }
        }
        return fill(scratch);
    }

    private static boolean resetOwned(Object slot) {
        if (slot instanceof KeyCounterAccessor counter) {
            counter.aco$lists().clear();
            return true;
        }
        return false;
    }

    private KeyCounter[] fill(KeyCounter[] counters) {
        for (int i = 0; i < keys.size(); i++) {
            counters[slots.getInt(i)].add(keys.get(i), amounts.getLong(i));
        }
        return counters;
    }
}
