package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEFluidKey;
import java.util.Arrays;

/**
 * One read of a target's tanks ({@link TargetCells#TANKS}) against the fluid keys of one copy ({@link CopyInputs}),
 * into arrays kept between reads: for each tank what it holds (the index of the copy's key it holds, {@link #EMPTY}, or
 * {@link #OTHER} for a fluid of no key of the copy), its amount and capacity, and for an empty tank the copy's fluid
 * keys it would take (a bit per key index). From it, each key's room no other key of the copy can take
 * ({@link #rooms}), and whether a later read shows exactly one copy gone in where the room was ({@link #leadsTo}).
 */
final class CellRead {
    static final int EMPTY = -1;
    static final int OTHER = -2;
    private int count;
    private int[] holder = new int[0];
    private long[] amount = new long[0];
    private long[] capacity = new long[0];
    private long[] accepts = new long[0];
    private long[] gained = new long[0];

    /** Reads every tank of {@code cells} once. */
    void read(TargetCells cells, CopyInputs inputs) {
        count = Math.max(cells.tanks(), 0);
        grow(Math.max(count, inputs.size()));
        for (int tank = 0; tank < count; tank++) {
            amount[tank] = cells.tankAmount(tank);
            capacity[tank] = cells.tankCapacity(tank);
            holder[tank] = held(cells, tank, inputs);
            accepts[tank] = holder[tank] == EMPTY ? accepted(cells, tank, inputs) : 0L;
        }
    }

    private void grow(int size) {
        if (holder.length < size) {
            holder = Arrays.copyOf(holder, size);
            amount = Arrays.copyOf(amount, size);
            capacity = Arrays.copyOf(capacity, size);
            accepts = Arrays.copyOf(accepts, size);
            gained = Arrays.copyOf(gained, size);
        }
    }

    private static int held(TargetCells cells, int tank, CopyInputs inputs) {
        if (cells.tankAmount(tank) <= 0L) {
            return EMPTY;
        }
        for (int key = 0; key < inputs.size(); key++) {
            if (inputs.key(key) instanceof AEFluidKey && cells.tankHolds(tank, inputs.key(key))) {
                return key;
            }
        }
        return OTHER;
    }

    private static long accepted(TargetCells cells, int tank, CopyInputs inputs) {
        long mask = 0L;
        for (int key = 0; key < inputs.size(); key++) {
            if (inputs.key(key) instanceof AEFluidKey && cells.tankAccepts(tank, inputs.key(key))) {
                mask |= 1L << key;
            }
        }
        return mask;
    }

    /**
     * Each fluid key's room no other key of the copy can take, into {@code rooms} by key index: in tank order, the free
     * space of the tanks that hold it and the whole of the empty tanks that take it and no other fluid key of the copy,
     * up to the first empty tank another fluid key of the copy may also take. A batch of that room lands where no other
     * key could have gone first, whichever of these tanks the handler fills first (its tanks in order, or a fluid's own
     * tanks first): a fill that reached that shared tank before the key's own room would run out is never asked.
     */
    void rooms(long[] rooms, CopyInputs inputs) {
        Arrays.fill(rooms, 0, inputs.size(), 0L);
        long shared = 0L;
        for (int tank = 0; tank < count; tank++) {
            int key = owner(tank);
            if (key >= 0 && (shared & 1L << key) == 0L) {
                rooms[key] += Math.max(0L, capacity[tank] - amount[tank]);
            }
            shared |= contested(tank);
        }
    }

    /** The key a tank belongs to: the one it holds, or the one alone it would take empty; else -1. */
    private int owner(int tank) {
        return holder[tank] >= 0 ? holder[tank] : alone(accepts[tank]);
    }

    /** The fluid keys an empty tank would take when it takes more than one of them, else none. */
    private long contested(int tank) {
        return holder[tank] == EMPTY && Long.bitCount(accepts[tank]) > 1 ? accepts[tank] : 0L;
    }

    /** The one key a mask names, or -1 when it names none or several. */
    private static int alone(long mask) {
        return Long.bitCount(mask) == 1 ? Long.numberOfTrailingZeros(mask) : -1;
    }

    /**
     * Whether {@code after}, read after one copy went in, shows exactly that copy where this read put each key's room:
     * no capacity changed, no fluid of another key or of none of the copy moved, a tank that held a key gained only
     * that key, an empty tank took only the one key it alone takes, and each key gained its amount of one copy.
     */
    boolean leadsTo(CellRead after, CopyInputs inputs) {
        if (after.count != count) {
            return false;
        }
        Arrays.fill(after.gained, 0, inputs.size(), 0L);
        for (int tank = 0; tank < count; tank++) {
            if (!kept(after, tank) || !moved(after, tank)) {
                return false;
            }
            int now = after.holder[tank];
            if (now >= 0) {
                after.gained[now] += after.amount[tank] - amount[tank];
            }
        }
        return after.oneCopy(inputs);
    }

    /** No capacity changed, no tank lost any fluid, and a fluid of none of the copy's keys did not move. */
    private boolean kept(CellRead after, int tank) {
        boolean still = holder[tank] != OTHER || after.amount[tank] == amount[tank];
        return capacity[tank] == after.capacity[tank] && after.amount[tank] >= amount[tank] && still;
    }

    /** The tank holds what it held, or, empty before, the one key it alone takes. */
    private boolean moved(CellRead after, int tank) {
        int now = after.holder[tank];
        int was = holder[tank];
        return was == now || was == EMPTY && now >= 0 && alone(accepts[tank]) == now;
    }

    /** Whether each fluid key gained the amount of one copy (this read's gains, booked by {@link #leadsTo}). */
    private boolean oneCopy(CopyInputs inputs) {
        for (int key = 0; key < inputs.size(); key++) {
            long expected = inputs.key(key) instanceof AEFluidKey ? inputs.amount(key) : 0L;
            if (gained[key] != expected) {
                return false;
            }
        }
        return true;
    }
}
