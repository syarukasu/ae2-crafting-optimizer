package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.plan.SlotTakes;
import java.math.BigInteger;

/**
 * What a task's input slots may still take, per key, as its plan chose ({@link SlotTakes}): a slot takes a key only up
 * to what is left of it here, so a slot that accepts several keys never takes one the plan gave another slot, whichever
 * the job holds first. Compact primitive columns; a row above a long keeps its exact amount beside it.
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
            if (s == slot) {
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

    /** Slot {@code slot} took {@code amount} of key {@code keyId}. */
    public void charge(int slot, int keyId, long amount) {
        int row = row(slot, keyId);
        if (row < 0 || amount <= 0L) {
            return;
        }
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
