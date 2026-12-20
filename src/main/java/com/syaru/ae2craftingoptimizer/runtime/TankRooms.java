package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.helpers.patternprovider.PatternProviderTarget;

/**
 * What one push of whole copies ({@link CopyInputs}) learned of its targets' space ({@link TargetCells}), target by
 * target (at most 8, by index), the copy's capacity model in three layers:
 * <ol>
 *   <li>A target that declares room of its own for every key ({@link TargetCells#INDEPENDENT}): each key alone of
 *       its type.</li>
 *   <li>A target whose tanks are read ({@link TargetCells#TANKS}), for two or more keys of a kind of tank it shows (fluids,
 *       or chemicals of an integration, {@link TargetCells#prepare}): each key's room
 *       no other key of the copy can take ({@link CellRead#rooms}). The first copy into it goes alone and is checked
 *       ({@link #before}, {@link #after}): exactly one copy where the read put the room, and every key's room still
 *       taken whole by a simulation. Then the target is trusted and takes batches of that room; otherwise it is
 *       distrusted and takes one copy at a time for the rest of the push, as AE2's push does.</li>
 *   <li>An ME storage ({@link TargetCells#STORAGE}): keys of different types may share one byte budget, so a copy of
 *       several types goes one at a time; within a type, as an opaque target.</li>
 * </ol>
 * Any other target keeps the measure of its first copy ({@link TankSizes}).
 */
final class TankRooms {
    private static final int OPAQUE = 0;
    private static final int READ = 1;
    private static final int DISTRUSTED = 2;
    private static final int PENDING = 16;
    private static final int TRUSTED = 8;
    private final CellRead read = new CellRead();
    private final CellRead check = new CellRead();
    private long[] rooms = new long[0];
    /** The target {@link #look} last read; {@link #mode} is its. */
    private int current = -1;
    /** Per target index: trusted (bit {@code TRUSTED + i}), distrusted (bit i), its first copy checked (bit {@code PENDING + i}). */
    private int marks;
    /** OPAQUE, READ, DISTRUSTED, or the shape of a STORAGE or INDEPENDENT target, plus 8. */
    private int mode;

    /** A new push: nothing read, trusted or distrusted. */
    void reset() {
        current = -1;
        marks = 0;
        mode = OPAQUE;
    }

    /** Looks at target {@code target} before its next chunk: reads its tanks when the copy's tank keys share them. */
    void look(int target, TargetCells cells, CopyInputs inputs) {
        current = target;
        mode = modeOf(target, cells, inputs);
        if (mode == READ) {
            read.read(cells, inputs);
            fit(inputs.size());
            read.rooms(rooms, inputs);
        }
    }

    private int modeOf(int target, TargetCells cells, CopyInputs inputs) {
        int shape = cells.shape();
        if (shape != TargetCells.TANKS) {
            return shape == TargetCells.OPAQUE ? OPAQUE : shape + 8;
        }
        if ((marks & 1 << target) != 0) {
            return DISTRUSTED;
        }
        return readable(cells, inputs) ? READ : OPAQUE;
    }

    /** Two tank keys or more ({@link TargetCells#prepare}, which readies the view), and a copy a key mask can hold. */
    private static boolean readable(TargetCells cells, CopyInputs inputs) {
        return inputs.size() <= Long.SIZE && cells.prepare(inputs) > 1;
    }

    private void fit(int size) {
        if (rooms.length < size) {
            rooms = new long[Math.max(size, rooms.length * 2)];
        }
    }

    /** Whether target {@code target} declared independent room per key. */
    boolean independent(int target) {
        return current == target && mode == TargetCells.INDEPENDENT + 8;
    }

    /** Whether key {@code key} on target {@code target} goes by the room the tanks show ({@link #room}). */
    boolean reads(int target, int key, CopyInputs inputs) {
        return current == target && mode == READ && read.reads(key);
    }

    /** The room of key {@code key} no other key of the copy can take, as the last read of the target showed it. */
    long room(int key) {
        return rooms[key];
    }

    /** Whether the target's own measure of its first copy ({@link TankSizes}) stands aside for this model. */
    boolean overrides(int target) {
        return current == target && mode != OPAQUE && mode != TargetCells.STORAGE + 8;
    }

    /**
     * The chunk of target {@code target} of {@code joint} whole copies: one copy for an ME storage and a copy of
     * several key types, for a distrusted target, and for a read target not trusted yet (its first copy, then checked).
     */
    long cap(int target, long joint, CopyInputs inputs) {
        if (current != target) {
            return joint;
        }
        if (firstCopy(target) && joint > 0L) {
            marks |= 1 << (PENDING + target);
        }
        return oneAtATime(target, inputs) ? Math.min(joint, 1L) : joint;
    }

    /** A read target whose first copy was not checked yet. */
    private boolean firstCopy(int target) {
        return mode == READ && (marks & 1 << (TRUSTED + target)) == 0;
    }

    private boolean oneAtATime(int target, CopyInputs inputs) {
        return mode == DISTRUSTED || mode == TargetCells.STORAGE + 8 && inputs.types() > 1 || firstCopy(target);
    }

    /** Whether the next copy into target {@code target} is its first, to be checked. */
    boolean pending(int target) {
        return (marks & 1 << (PENDING + target)) != 0;
    }

    /** Reads the target's tanks just before its first copy goes in. */
    void before(TargetCells cells, CopyInputs inputs) {
        read.read(cells, inputs);
    }

    /**
     * Reads the target's tanks after its first copy went in and trusts the target when they show exactly that copy
     * where the room was, and a simulation of every key still takes the whole room the tanks show; else distrusts it.
     */
    void after(int target, TargetCells cells, PatternProviderTarget sim, CopyInputs inputs) {
        check.read(cells, inputs);
        boolean trusted = read.leadsTo(check, inputs) && simulated(sim, inputs);
        marks &= ~(1 << (PENDING + target));
        marks |= trusted ? 1 << (TRUSTED + target) : 1 << target;
    }

    /** Whether {@code sim} takes the whole room of every tank key the check read shows (no budget hidden behind it). */
    private boolean simulated(PatternProviderTarget sim, CopyInputs inputs) {
        fit(inputs.size());
        check.rooms(rooms, inputs);
        for (int key = 0; key < inputs.size(); key++) {
            long room = Math.min(rooms[key], Integer.MAX_VALUE);
            if (check.reads(key) && room > 0L
                    && sim.insert(inputs.key(key), room, Actionable.SIMULATE) != room) {
                return false;
            }
        }
        return true;
    }
}
