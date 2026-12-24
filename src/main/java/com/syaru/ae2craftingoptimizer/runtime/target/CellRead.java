package com.syaru.ae2craftingoptimizer.runtime.target;

import java.util.Arrays;

/**
 * One read of a target's tanks ({@link TargetCells#TANKS}) against the tank keys of one copy ({@link CopyInputs}, the
 * keys the view readied for it, {@link TargetCells#tankKey}: fluids, or chemicals of an integration), into arrays kept
 * between reads: for each tank what it holds (the index of the copy's key it holds, {@link #EMPTY}, or {@link #OTHER} for
 * content of no key of the copy), its amount and capacity, and for an empty tank the copy's tank keys it would take (a
 * bit per key index). From it, each key's room no other key of the copy can take ({@link #rooms}), and whether a later
 * read shows exactly one copy gone in where the room was ({@link #leadsTo}). Where an empty tank may be the very storage
 * an empty tank of another handler is ({@link TargetCells#emptiesShared}), each empty tank is read as {@link #SHARED}:
 * no key's own room.
 */
final class CellRead {
    static final int EMPTY = -1;
    static final int OTHER = -2;
    /** An empty tank that may be the storage an empty tank of another handler of the target is. */
    static final int SHARED = -3;
    private int count;
    private int[] holder = new int[0];
    private long[] amount = new long[0];
    private long[] capacity = new long[0];
    private long[] accepts = new long[0];
    /** The copy's tank keys, a bit per key index, as this read found them. */
    private long keys;

    /** Reads every tank of {@code cells} once (readied for {@code inputs}, {@link TargetCells#prepare}). */
    void read(TargetCells cells, CopyInputs inputs) {
        count = Math.max(cells.tanks(), 0);
        grow(Math.max(count, inputs.size()));
        keys = tankKeys(cells, inputs);
        int empty = cells.emptiesShared() ? SHARED : EMPTY;
        for (int tank = 0; tank < count; tank++) {
            amount[tank] = cells.tankAmount(tank);
            capacity[tank] = cells.tankCapacity(tank);
            int held = held(cells, tank, inputs);
            holder[tank] = held == EMPTY ? empty : held;
            accepts[tank] = held == EMPTY ? accepted(cells, tank, inputs) : 0L;
        }
    }

    private static long tankKeys(TargetCells cells, CopyInputs inputs) {
        long mask = 0L;
        for (int key = 0; key < inputs.size(); key++) {
            mask |= cells.tankKey(inputs.key(key)) ? 1L << key : 0L;
        }
        return mask;
    }

    /** Whether key {@code key} is one of the tank keys this read was made for. */
    boolean reads(int key) {
        return (keys & 1L << key) != 0L;
    }

    private void grow(int size) {
        if (holder.length < size) {
            holder = Arrays.copyOf(holder, size);
            amount = Arrays.copyOf(amount, size);
            capacity = Arrays.copyOf(capacity, size);
            accepts = Arrays.copyOf(accepts, size);
        }
    }

    private int held(TargetCells cells, int tank, CopyInputs inputs) {
        if (cells.tankAmount(tank) <= 0L) {
            return EMPTY;
        }
        for (int key = 0; key < inputs.size(); key++) {
            if (reads(key) && cells.tankHolds(tank, inputs.key(key))) {
                return key;
            }
        }
        return OTHER;
    }

    private long accepted(TargetCells cells, int tank, CopyInputs inputs) {
        long mask = 0L;
        for (int key = 0; key < inputs.size(); key++) {
            if (reads(key) && cells.tankAccepts(tank, inputs.key(key))) {
                mask |= 1L << key;
            }
        }
        return mask;
    }

    /**
     * Each tank key's room no other key of the copy can take, into {@code rooms} by key index: in tank order, the free
     * space of the tanks that hold it and the whole of the empty tanks that take it and no other tank key of the copy,
     * up to the first empty tank another tank key of the copy may also take (with shared empties, the first empty tank
     * it may take at all). A batch of that room lands where no other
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

    /** The key a tank belongs to: the one it holds, or the one alone it would take empty (not shared); else -1. */
    private int owner(int tank) {
        return holder[tank] == EMPTY ? alone(accepts[tank]) : Math.max(holder[tank], -1);
    }

    /** The tank keys an empty tank would take when another key may take it first (more than one, or shared), else none. */
    private long contested(int tank) {
        boolean contested = holder[tank] == SHARED || holder[tank] == EMPTY && Long.bitCount(accepts[tank]) > 1;
        return contested ? accepts[tank] : 0L;
    }

    /** The one key a mask names, or -1 when it names none or several. */
    private static int alone(long mask) {
        return Long.bitCount(mask) == 1 ? Long.numberOfTrailingZeros(mask) : -1;
    }

    /**
     * Whether {@code after}, read after one copy went in, shows exactly that copy where this read put each key's room:
     * no capacity changed, no content of another key or of none of the copy moved, a tank that held a key gained only
     * that key, an empty tank took only the one key it alone takes, and each key gained its amount of one copy (both
     * reads made for the same tank keys).
     */
    boolean leadsTo(CellRead after, CopyInputs inputs) {
        if (!sameRead(after)) {
            return false;
        }
        for (int tank = 0; tank < count; tank++) {
            if (!kept(after, tank) || !moved(after, tank)) {
                return false;
            }
        }
        return oneCopy(after, inputs);
    }

    /** Both reads saw as many tanks, for the same tank keys. */
    private boolean sameRead(CellRead after) {
        return after.count == count && after.keys == keys;
    }

    /** No capacity changed, no tank lost any content, and content of none of the copy's keys did not move. */
    private boolean kept(CellRead after, int tank) {
        boolean still = holder[tank] != OTHER || after.amount[tank] == amount[tank];
        return capacity[tank] == after.capacity[tank] && after.amount[tank] >= amount[tank] && still;
    }

    /** The tank holds what it held, or, empty before, the one key it alone takes. */
    private boolean moved(CellRead after, int tank) {
        int now = after.holder[tank];
        int was = holder[tank];
        boolean empty = was == EMPTY || was == SHARED;
        return was == now || empty && now >= 0 && alone(accepts[tank]) == now;
    }

    /** Whether each tank key gained the amount of one copy in the tanks {@code after} shows holding it. */
    private boolean oneCopy(CellRead after, CopyInputs inputs) {
        for (int key = 0; key < inputs.size(); key++) {
            long expected = reads(key) ? inputs.amount(key) : 0L;
            if (gained(after, key) != expected) {
                return false;
            }
        }
        return true;
    }

    private long gained(CellRead after, int key) {
        long gained = 0L;
        for (int tank = 0; tank < count; tank++) {
            gained += after.holder[tank] == key ? after.amount[tank] - amount[tank] : 0L;
        }
        return gained;
    }
}
