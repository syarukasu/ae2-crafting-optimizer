package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/**
 * What a planned task's crafts take in all, per input slot and key (dense key ids, amounts in items up to
 * {@code 10^1024}): the plan's own choice for every slot, which the job keeps to ({@code SlotBudget}). Of a tool a craft
 * leaves worn the amount is how often the slot takes one, worn however far, under a slot number of its own ({@link #tools}).
 * Immutable once built.
 */
public final class SlotTakes {
    private final int[] slots;
    private final int[] keys;
    private final BigInteger[] amounts;

    private SlotTakes(int[] slots, int[] keys, BigInteger[] amounts) {
        this.slots = slots;
        this.keys = keys;
        this.amounts = amounts;
    }

    /** The number under which slot {@code slot}'s tools are kept. */
    public static int tools(int slot) {
        return ~slot;
    }

    /** How many rows (slot and key) it holds. */
    public int size() {
        return slots.length;
    }

    public int slot(int row) {
        return slots[row];
    }

    public int key(int row) {
        return keys[row];
    }

    public BigInteger amount(int row) {
        return amounts[row];
    }

    /** Collects rows, a positive amount each, in any order; one row per slot and key. */
    public static final class Builder {
        private final IntArrayList slots = new IntArrayList();
        private final IntArrayList keys = new IntArrayList();
        private final ObjectArrayList<BigInteger> amounts = new ObjectArrayList<>();

        /** Adds {@code amount} items of key {@code keyId} to slot {@code slot}; a zero amount adds nothing. */
        public Builder add(int slot, int keyId, BigInteger amount) {
            if (amount.signum() != 0) {
                slots.add(slot);
                keys.add(keyId);
                amounts.add(AmountMath.requirePositiveWithinLimit(amount, "slot take"));
            }
            return this;
        }

        public SlotTakes build() {
            return new SlotTakes(slots.toIntArray(), keys.toIntArray(), amounts.toArray(new BigInteger[0]));
        }
    }
}
