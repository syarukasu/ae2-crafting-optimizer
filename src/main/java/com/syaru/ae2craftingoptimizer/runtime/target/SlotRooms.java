package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEItemKey;

/** How much of an item one slot of a push target takes: what two items of a copy share a target's free slots by. */
@FunctionalInterface
public interface SlotRooms {
    /** Slots of an unknown target: a stack each. */
    SlotRooms STACKS = CopyInputs::stackSize;

    /** The most of {@code item} one slot of the target takes now, a stack at least. */
    long of(AEItemKey item);

    /** {@code target}'s own view of its slots when it has one (a fixture's target), else {@link #STACKS}. */
    static SlotRooms own(Object target) {
        return target instanceof SlotRooms rooms ? rooms : STACKS;
    }
}
