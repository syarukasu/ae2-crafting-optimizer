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

    /** What slot {@code slot} may still take of key {@code keyId}, at most the largest long. */
    public long left(int slot, int keyId) {
        int row = row(slot, keyId);
        return row < 0 ? 0L : left[row];
    }

    /**
     * How often slot {@code slot} may still take a tool whose key {@code kind} accepts, at most the largest long; -1 where the
     * plan gave it none of the kind.
     */
    public long uses(int slot, IntPredicate kind) {
        long uses = -1L;
        for (int row = 0; row < slots.length; row++) {
            if (slots[row] == SlotTakes.tools(slot) && kind.test(keys[row])) {
                uses = Math.max(uses, 0L);
                uses = left[row] > Long.MAX_VALUE - uses ? Long.MAX_VALUE : uses + left[row];
            }
        }
        return uses;
    }

    /** Slot {@code slot} took a tool whose key {@code kind} accepts {@code times} times. */
    public void wear(int slot, IntPredicate kind, long times) {
        long open = times;
        for (int row = 0; row < slots.length && open > 0L; row++) {
            if (slots[row] == SlotTakes.tools(slot) && kind.test(keys[row])) {
                long taken = Math.min(open, left[row]);
                charge(row, taken);
                open -= taken;
            }
        }
    }

    /** Slot {@code slot} took {@code amount} of key {@code keyId}. */
    public void charge(int slot, int keyId, long amount) {
        int row = row(slot, keyId);
        if (row >= 0 && amount > 0L) {
            charge(row, amount);
        }
    }

    private void charge(int row, long amount) {
        if (overflow != null && overflow[row] != null) {
            store(row, overflow[row].subtract(BigInteger.valueOf(amount)));
        } else {
            left[row] = Math.max(0L, left[row] - amount);
        }
    }

    private int row(int slot, int keyId) {
        for (int row = 0; row < slots.length; row++) {
            if (slots[row] == slot && keys[row] == keyId) {
                return row;
            }
        }
        return -1;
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
