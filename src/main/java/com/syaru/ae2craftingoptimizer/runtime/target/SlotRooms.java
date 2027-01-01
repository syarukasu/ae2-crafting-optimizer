package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEItemKey;

/** How much of an item one slot of a push target takes: what two items of a copy share a target's free slots by. */
@FunctionalInterface
public interface SlotRooms {
    /** Slots of an unknown target: a stack each. */
    SlotRooms STACKS = CopyInputs::stackSize;
    /** {@link #sure} of slots a simulated insert can count. */
    long COUNTED = -1L;

    /** The most of {@code item} one slot of the target takes now, a stack at least. */
    long of(AEItemKey item);

    /**
     * What {@code item} is sure to find in one slot of the target beside {@code sharing - 1} other items that take no more
     * than they are sure of themselves: slots so large ({@link LongSlots}) that what all of them take is past a long, and a
     * simulated insert cannot tell one of them from two. {@link #COUNTED} for any other target.
     */
    default long sure(AEItemKey item, int sharing) {
        return COUNTED;
    }

    /**
     * What goes on top of {@code item} in the first slot that takes it: room no other item can take. 0 when that slot is
     * empty, or for an unknown target.
     */
    default long onTop(AEItemKey item) {
        return 0L;
    }

    /** Something went into the target: what was told of its slots before is forgotten. */
    default void filled() {
        // Nothing is kept.
    }

    /** {@code target}'s own view of its slots when it has one (a fixture's target), else {@link #STACKS}. */
    static SlotRooms own(Object target) {
        return target instanceof SlotRooms rooms ? rooms : STACKS;
    }
}
