package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEKey;

/**
 * What a bulk push may know of one target's space besides what a simulated insert shows ({@link TargetSpaces}):
 * nothing ({@link #OPAQUE}); that it is an ME storage, whose keys of every type may share one byte budget
 * ({@link #STORAGE}); that the target declares room of its own for every key ({@link #INDEPENDENT}, API v5
 * {@code AcoTargetCapacity}); or its tanks ({@link #TANKS}), read as the handlers AE2's external storage fills show
 * them: the platform's fluid handler, and the handlers of other tanks an optional integration adds
 * ({@link ExtraTanks}, {@link TankGroups}).
 */
public interface TargetCells {
    int OPAQUE = 0;
    int STORAGE = 1;
    int INDEPENDENT = 2;
    int TANKS = 3;
    /** A target ACO knows nothing of. */
    TargetCells NONE = () -> OPAQUE;
    /** An ME storage. */
    TargetCells ME = () -> STORAGE;
    /** A target that declares independent room per key. */
    TargetCells DECLARED = () -> INDEPENDENT;

    /** One of {@link #OPAQUE}, {@link #STORAGE}, {@link #INDEPENDENT}, {@link #TANKS}. */
    int shape();

    /** The tanks of a {@link #TANKS} target. */
    default int tanks() {
        return 0;
    }

    /** What tank {@code tank} holds now, 0 when empty. */
    default long tankAmount(int tank) {
        return 0L;
    }

    default long tankCapacity(int tank) {
        return 0L;
    }

    /** Whether tank {@code tank} holds some of {@code key} (its fluid and its tag). */
    default boolean tankHolds(int tank, AEKey key) {
        return false;
    }

    /** Whether tank {@code tank} would take {@code key} were it empty (the handler's validity check). */
    default boolean tankAccepts(int tank, AEKey key) {
        return false;
    }

    /**
     * Readies the tanks to read for the copy {@code inputs} and answers how many of its keys they are for (its tank
     * keys, {@link #tankKey}); fewer than two: nothing to read. A view counts only the keys of a kind of tank it shows
     * two or more of in the copy, so a lone key of its kind keeps the target to itself as before.
     */
    default int prepare(CopyInputs inputs) {
        return 0;
    }

    /** Whether {@code key} is one of the copy's keys the readied tanks ({@link #prepare}) are for. */
    default boolean tankKey(AEKey key) {
        return false;
    }

    /**
     * Whether an empty tank shown may be the very storage an empty tank of another handler shown is (one tank that
     * takes one kind of content at a time, shown by each handler): every empty tank then counts as one another key
     * may take first.
     */
    default boolean emptiesShared() {
        return false;
    }

    /** {@code target}'s own view of its space when it has one (a fixture's target), else {@link #NONE}. */
    static TargetCells of(Object target) {
        return target instanceof TargetCells cells ? cells : NONE;
    }
}
