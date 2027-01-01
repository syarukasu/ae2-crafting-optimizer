package com.syaru.ae2craftingoptimizer.compat.mekanism;

import mekanism.api.inventory.ISidedItemHandler;
import net.minecraft.core.Direction;

/** What Mekanism's item handler of a face stands for, reached through a mixin. */
public interface ProxySlots {
    ISidedItemHandler aco$inventory();

    Direction aco$side();

    /** Whether the face takes nothing in now. */
    boolean aco$closed();
}
