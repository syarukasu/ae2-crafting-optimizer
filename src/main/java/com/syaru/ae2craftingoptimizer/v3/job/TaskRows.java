package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.plan.SlotTakes;
import java.math.BigInteger;

/**
 * Per-job task data in plan order. The common checks read compact primitive columns. Only a job
 * with an outstanding count above Long.MAX_VALUE needs the overflow column. No IDs are persisted.
 */
public final class TaskRows {
    private final long[] remaining;
    private final int[] blockers;
    private final long[] inventory;
    private final long[] storage;
    private BigInteger[] overflow;
    private int size;

    public TaskRows(int capacity) {
        remaining = new long[capacity];
        blockers = new int[capacity];
        inventory = new long[capacity];
        storage = new long[capacity];
    }

    /** Adds a row while building a plan or reading a saved job. */
    public TaskState add(int patternId, BigInteger count) {
        return add(patternId, count, null);
    }

    /** Adds a row whose slots take what {@code takes} leaves them (null: as AE2's CPU chooses). */
    public TaskState add(int patternId, BigInteger count, SlotTakes takes) {
        return new TaskState(patternId, count, this, takes == null ? null : new SlotBudget(takes));
    }

    int append(BigInteger count) {
        AmountMath.requirePositiveWithinLimit(count, "remainingExecutions");
        int row = size;
        store(row, count);
        block(row, -1, TaskState.UNBLOCKED_VERSION, TaskState.UNBLOCKED_VERSION);
        size++;
        return row;
    }

    private void store(int row, BigInteger count) {
        if (count.bitLength() <= Long.SIZE - 1) {
            remaining[row] = count.longValue();
            if (overflow != null) {
                overflow[row] = null;
            }
        } else {
            if (overflow == null) {
                overflow = new BigInteger[remaining.length];
            }
            remaining[row] = Long.MAX_VALUE;
            overflow[row] = count;
        }
    }

    BigInteger exact(int row) {
        return overflow != null && overflow[row] != null ? overflow[row] : BigInteger.valueOf(remaining[row]);
    }

    long clamped(int row) {
        return remaining[row];
    }

    void subtract(int row, long count) {
        if (remaining[row] == Long.MAX_VALUE && overflow != null && overflow[row] != null) {
            store(row, overflow[row].subtract(BigInteger.valueOf(count)));
        } else {
            remaining[row] = Math.max(0L, remaining[row] - count);
        }
    }

    void block(int row, int key, long stock, long network) {
        blockers[row] = key;
        inventory[row] = stock;
        storage[row] = network;
    }

    int blocker(int row) {
        return blockers[row];
    }

    long inventory(int row) {
        return inventory[row];
    }

    long storage(int row) {
        return storage[row];
    }
}
