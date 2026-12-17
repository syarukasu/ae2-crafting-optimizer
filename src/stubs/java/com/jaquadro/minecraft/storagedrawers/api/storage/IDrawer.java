package com.jaquadro.minecraft.storagedrawers.api.storage;

import net.minecraft.world.item.ItemStack;

/** Storage Drawers 12.14.3 compile-only view. */
public interface IDrawer {
    boolean isEnabled();
    boolean isEmpty();
    IDrawerAttributes getAttributes();
    ItemStack getStoredItemPrototype();
    int getStoredItemCount();
}
