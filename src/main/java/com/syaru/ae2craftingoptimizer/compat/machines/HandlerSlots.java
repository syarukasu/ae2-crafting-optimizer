package com.syaru.ae2craftingoptimizer.compat.machines;

import net.minecraftforge.items.IItemHandler;

/** Storage-bus extraction asks for this size before each slot. Child inventories can change at any call. */
public final class HandlerSlots {
    private HandlerSlots() {
    }

    public static int sum(IItemHandler[] handlers) {
        int count = 0;
        for (IItemHandler handler : handlers) {
            count += handler.getSlots();
        }
        return count;
    }
}
