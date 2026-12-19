package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;

/**
 * What a bulk push may know of one target's space besides what a simulated insert shows ({@link TargetSpaces}):
 * nothing ({@link #OPAQUE}); that it is an ME storage, whose keys of every type may share one byte budget
 * ({@link #STORAGE}); that the target declares room of its own for every key ({@link #INDEPENDENT}, API v5
 * {@code AcoTargetCapacity}); or its fluid tanks, read as the platform's fluid handler shows them ({@link #TANKS}).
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

    /** {@code target}'s own view of its space when it has one (a fixture's target), else {@link #NONE}. */
    static TargetCells of(Object target) {
        return target instanceof TargetCells cells ? cells : NONE;
    }
}
