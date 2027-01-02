package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.plan.SlotTakes;
import java.math.BigInteger;
import java.util.function.IntPredicate;

/**
 * What a task's input slots may still take, per key, as its plan chose ({@link SlotTakes}): a slot takes a key only up
 * to what is left of it here, so a slot that accepts several keys never takes one the plan gave another slot, whichever
 * the job holds first. Of a tool a craft leaves worn it keeps how often the slot still takes one of its kind ({@link
 * SlotTakes#tools}). Compact primitive columns; a row above a long keeps its exact amount beside it.
 */
public final class SlotBudget {
    private final int[] slots;
    private final int[] keys;
    private final long[] left;
    private BigInteger[] overflow;

    /** The budget of {@code takes}, all of it left. */
    public SlotBudget(SlotTakes takes) {
        int size = takes.size();
        slots = new int[size];
        keys = new int[size];
        left = new long[size];
        for (int row = 0; row < size; row++) {
            slots[row] = takes.slot(row);
            keys[row] = takes.key(row);
            store(row, takes.amount(row));
        }
    }

    private void store(int row, BigInteger amount) {
        if (amount.bitLength() < Long.SIZE) {
            left[row] = amount.longValue();
            if (overflow != null) {
                overflow[row] = null;
            }
            return;
        }
        if (overflow == null) {
            overflow = new BigInteger[left.length];
        }
        left[row] = Long.MAX_VALUE;
        overflow[row] = amount;
    }

    /** Whether the plan gave slot {@code slot} anything (a slot it gave nothing is not held to the budget). */
    public boolean holds(int slot) {
        for (int s : slots) {
            if (s == slot || s == SlotTakes.tools(slot)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the plan has slot {@code slot} wear a tool ({@link SlotTakes#tools}): its rows count uses, not items. */
    public boolean wears(int slot) {
        for (int s : slots) {
            if (s == SlotTakes.tools(slot)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the plan gave slot {@code slot} key {@code keyId} itself, or as a tool. */
    public boolean gave(int slot, int keyId) {
        for (int row = 0; row < slots.length; row++) {
            if (mine(row, slot) && keys[row] == keyId) {
                return true;
            }
        }
        return false;
    }

    /**
     * What the slots but {@code slot} may still take of key {@code keyId} itself (not as a tool), at most the largest long;
     * every slot's where {@code slot} is negative.
     */
    public long others(int slot, int keyId) {
        long left = 0L;
        for (int row = 0; row < slots.length; row++) {
            if (slots[row] >= 0 && slots[row] != slot && keys[row] == keyId) {
                left = this.left[row] > Long.MAX_VALUE - left ? Long.MAX_VALUE : left + this.left[row];
            }
        }
        return left;
    }

    /**
     * What slot {@code slot} may still take of the keys {@code kind} accepts, at most the largest long: of a tool, how often it
     * may still take one of them.
     */
    public long left(int slot, IntPredicate kind) {
        long left = 0L;
        for (int row = 0; row < slots.length; row++) {
            if (mine(row, slot) && kind.test(keys[row])) {
                left = this.left[row] > Long.MAX_VALUE - left ? Long.MAX_VALUE : left + this.left[row];
            }
        }
        return left;
    }

    /** Slot {@code slot} took {@code amount} of keys {@code kind} accepts (of a tool, as often), charged in the plan's order. */
    public void charge(int slot, IntPredicate kind, long amount) {
        long open = amount;
        for (int row = 0; row < slots.length && open > 0L; row++) {
            if (mine(row, slot) && kind.test(keys[row])) {
                long taken = Math.min(open, left[row]);
                charge(row, taken);
                open -= taken;
            }
        }
    }

    private boolean mine(int row, int slot) {
        return slots[row] == slot || slots[row] == SlotTakes.tools(slot);
    }

    private void charge(int row, long amount) {
        if (overflow != null && overflow[row] != null) {
            store(row, overflow[row].subtract(BigInteger.valueOf(amount)));
        } else {
            left[row] = Math.max(0L, left[row] - amount);
        }
    }

    /** What is left, as a plan's takes (to save the job). */
    public SlotTakes remaining() {
        SlotTakes.Builder builder = new SlotTakes.Builder();
        for (int row = 0; row < slots.length; row++) {
            BigInteger exact = overflow != null && overflow[row] != null ? overflow[row] : BigInteger.valueOf(left[row]);
            builder.add(slots[row], keys[row], exact);
        }
        return builder.build();
    }
}
