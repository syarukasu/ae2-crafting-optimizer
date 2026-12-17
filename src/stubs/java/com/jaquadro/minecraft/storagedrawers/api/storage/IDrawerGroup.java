package com.jaquadro.minecraft.storagedrawers.api.storage;

/** Storage Drawers 12.14.3 compile-only view. */
public interface IDrawerGroup {
    boolean isGroupValid();
    int getDrawerCount();
    int[] getAccessibleDrawerSlots();
    IDrawer getDrawer(int index);
}
