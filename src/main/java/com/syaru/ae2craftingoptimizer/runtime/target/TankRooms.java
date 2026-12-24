package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.config.Actionable;
import java.util.Arrays;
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
 * Any other target keeps the measure of its first copy ({@link CopyTargets.Sizes}).
 */
final class TankRooms {
    private static final int OPAQUE = 0;
    private static final int READ = 1;
    private static final int DISTRUSTED = 2;
    /** Per target: distrusted, trusted, its first copy to be checked. */
    private static final byte DISTRUST = 1;
    private static final byte TRUST = 2;
    private static final byte PENDING = 4;
    /** Its first copy showed keys of different types taking room from one another ({@link #crossShared}). */
    private static final byte CROSS = 8;
    /**
     * The most room of a key a check verifies ({@link #simulated}, which asks a simulation for it): a tank handler that
     * counts in int cannot show more. A batch goes by no more room than that ({@link #room}), whatever the tanks read.
     */
    private static final long VERIFIED = Integer.MAX_VALUE;
    private final CellRead read = new CellRead();
    private final CellRead check = new CellRead();
    private long[] rooms = new long[0];
    /** The target {@link #look} last read; {@link #mode} is its. */
    private int current = -1;
    /** Per target index, as many as the push has: {@link #DISTRUST}, {@link #TRUST} and {@link #PENDING} bits. */
    private byte[] marks = new byte[0];
    /** OPAQUE, READ, DISTRUSTED, or the shape of a STORAGE or INDEPENDENT target, plus 8. */
    private int mode;

    /** A new push: nothing read, trusted or distrusted. */
    void reset() {
        current = -1;
        Arrays.fill(marks, (byte) 0);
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
        if (has(target, DISTRUST)) {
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
        return Math.min(rooms[key], VERIFIED);
    }

    /** Whether the target's own measure of its first copy ({@link CopyTargets.Sizes}) stands aside for this model. */
    boolean overrides(int target) {
        return current == target && mode != OPAQUE && mode != TargetCells.STORAGE + 8;
    }

    /**
     * The chunk of target {@code target} of {@code joint} whole copies: one copy for an ME storage and a copy of
     * several key types, for a distrusted target, for a read target not trusted yet (its first copy, then checked), and
     * for a target whose first copy showed key types sharing its space ({@link #crossShared}).
     */
    long cap(int target, long joint, CopyInputs inputs) {
        if (current != target) {
            return joint;
        }
        if (firstCopy(target) && joint > 0L) {
            mark(target, PENDING, true);
        }
        return oneAtATime(target, inputs) ? Math.min(joint, 1L) : joint;
    }

    /** A read target whose first copy was not checked yet. */
    private boolean firstCopy(int target) {
        return mode == READ && !has(target, TRUST);
    }

    private boolean oneAtATime(int target, CopyInputs inputs) {
        return mode == DISTRUSTED || mode == TargetCells.STORAGE + 8 && inputs.types() > 1 || firstCopy(target)
                || has(target, CROSS);
    }

    /**
     * Target {@code target}'s first copy showed a key of one type taking room another type's key could have used: the
     * types share one space (a budget, or slots any key may take), whose bounds no simulation of a key alone shows. The
     * rest of the push goes one copy at a time, as AE2's push per copy.
     */
    void crossShared(int target) {
        mark(target, CROSS, true);
    }

    /** Whether the next copy into target {@code target} is its first, to be checked. */
    boolean pending(int target) {
        return has(target, PENDING);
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
        mark(target, PENDING, false);
        mark(target, trusted ? TRUST : DISTRUST, true);
    }

    /** Whether {@code sim} takes the whole room of every tank key the check read shows (no budget hidden behind it). */
    private boolean simulated(PatternProviderTarget sim, CopyInputs inputs) {
        fit(inputs.size());
        check.rooms(rooms, inputs);
        for (int key = 0; key < inputs.size(); key++) {
            long room = Math.min(rooms[key], VERIFIED);
            if (check.reads(key) && room > 0L
                    && sim.insert(inputs.key(key), room, Actionable.SIMULATE) != room) {
                return false;
            }
        }
        return true;
    }

    private boolean has(int target, byte bit) {
        return target < marks.length && (marks[target] & bit) != 0;
    }

    private void mark(int target, byte bit, boolean on) {
        if (target >= marks.length) {
            marks = Arrays.copyOf(marks, Math.max(target + 1, marks.length * 2));
        }
        marks[target] = (byte) (on ? marks[target] | bit : marks[target] & ~bit);
    }
}
