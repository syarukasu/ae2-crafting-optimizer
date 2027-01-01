package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * What decides which handlers one face of a machine shows, beside what {@link TargetStamp} watches: read when the face's
 * adapter was looked up, and compared before the adapter is used again ({@link KeptTargets}).
 */
public interface SideState {
    /** Whether the face would show the same handlers if it was looked up now. */
    boolean same();

    /** Whether the machine keeps its items, its fluids and its chemicals in places of their own. */
    boolean typesApart();

    /** The item slots the face shows, or null where they are only known through the handlers. */
    default ItemSlots slots() {
        return null;
    }

    /**
     * What is in the face's slots or tanks leaves no more room than this for {@code what}: where it is 0 an insert takes
     * nothing, whatever else the machine asks of what comes in. {@link Long#MAX_VALUE} where that is not known.
     */
    default long room(AEKey what) {
        ItemSlots slots = what instanceof AEItemKey ? slots() : null;
        return slots == null ? Long.MAX_VALUE : slots.room((AEItemKey) what);
    }

    /**
     * Whether {@code what}, a fluid or a chemical, only goes where it is in already, no tank being empty: what it takes is
     * then no room of another's.
     */
    default boolean seated(AEKey what) {
        return false;
    }

    /**
     * Counts every change of what the face's slots and tanks hold and of how much they may hold; null where one may go unseen.
     * While the count stands, what had no room ({@link #room}) has none.
     */
    default Changes changes() {
        return null;
    }

    /** The state of a face, or null for a block whose handlers may change unseen. */
    @FunctionalInterface
    interface Reader {
        SideState of(BlockEntity block, Direction face);
    }
}
