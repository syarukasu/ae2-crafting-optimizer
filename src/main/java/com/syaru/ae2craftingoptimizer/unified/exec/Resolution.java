package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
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

    /** Whether a slot of the processing pattern {@code details} takes another key than it lists. */
    boolean varies(IPatternDetails details) {
        if (!details.supportsPushInputsToExternalInventory()) {
            return false;
        }
        IPatternDetails.IInput[] inputs = details.getInputs();
        for (int i = 0; i < keys.size(); i++) {
            GenericStack[] listed = inputs[slots.getInt(i)].getPossibleInputs();
            if (amounts.getLong(i) > 0L && !ReservedTakes.lists(listed, keys.get(i))) {
                return true;
            }
        }
        return false;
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

    /**
     * Whether the copy is, slot by slot and nothing more, {@code grid}'s key times its cells: the per-slot
     * counters AE2's fill would empty to the last unit through {@code grid}, with no zero row beside them.
     */
    boolean exact(CraftingSlots grid) {
        if (keys.size() != grid.rows()) {
            return false;
        }
        for (int i = 0; i < keys.size(); i++) {
            if (slots.getInt(i) != i || amounts.getLong(i) != grid.needed(i) || !grid.key(i).equals(keys.get(i))) {
                return false;
            }
        }
        return true;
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
    KeyCounter[] refill(MatrixRows scratch) {
        scratch.begin();
        for (int i = 0; i < keys.size(); i++) {
            scratch.add(slots.getInt(i), keys.get(i), amounts.getLong(i));
        }
        return scratch.counters();
    }

    private KeyCounter[] fill(KeyCounter[] counters) {
        for (int i = 0; i < keys.size(); i++) {
            counters[slots.getInt(i)].add(keys.get(i), amounts.getLong(i));
        }
        return counters;
    }

    /**
     * The container items (buckets, tools) one copy of a slow-lane choice leaves, asked of AE2 only once the
     * choice is about to be pushed. A choice is made at every task visit, also by a visit whose providers then
     * take nothing; AE2's {@code getRemainingKey} fills the pattern's test grid and runs the recipe's
     * {@code getRemainingItems} each time. So the chosen templates are kept as they were taken, and the
     * remainders are asked for in the same order, with the same arguments, once per choice, before the first
     * provider gets a copy: a choice nobody takes asks nothing.
     */
    private static final class ContainerKeys {
        private final ObjectArrayList<IPatternDetails.IInput> inputs = new ObjectArrayList<>();
        private final ObjectArrayList<AEKey> templates = new ObjectArrayList<>();
        private final LongArrayList multiples = new LongArrayList();
        private final KeyCounter counter = new KeyCounter();
        private boolean resolved;

        /** Starts a choice. */
        void clear() {
            inputs.clear();
            templates.clear();
            multiples.clear();
            counter.clear();
            resolved = false;
        }

        /** The choice takes {@code count} multiples of {@code template} for {@code input}. */
        void taken(IPatternDetails.IInput input, AEKey template, long count) {
            inputs.add(input);
            templates.add(template);
            multiples.add(count);
        }

        /** Asks AE2 for the remainders of the choice, once: what each template leaves, times its multiples. */
        void resolve() {
            if (resolved) {
                return;
            }
            resolved = true;
            for (int i = 0; i < templates.size(); i++) {
                AEKey container = inputs.get(i).getRemainingKey(templates.get(i));
                if (container != null) {
                    counter.add(container, multiples.getLong(i));
                }
            }
        }

        /** The container items one copy leaves. */
        KeyCounter counter() {
            resolve();
            return counter;
        }
    }
}
