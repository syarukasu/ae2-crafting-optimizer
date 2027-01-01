package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import net.minecraftforge.items.IItemHandler;

/**
 * The item slots one face of a machine shows ({@link SideState#slots}), asked and filled without the handlers AE2's adapter
 * goes through for each of them. What goes in is what goes in through the adapter, slot by slot; an insert goes as far as
 * the slots have room, so that what it leaves finds no room after it either.
 */
public interface ItemSlots extends IItemHandler {
    /** As the adapter inserts {@code what}: what the slots take of {@code amount}, an int of it at most. */
    long insert(AEItemKey what, long amount, Actionable mode);

    /** What the slots hold leaves no more room than this for {@code what}; 0 where an insert takes nothing. */
    long room(AEItemKey what);
}
