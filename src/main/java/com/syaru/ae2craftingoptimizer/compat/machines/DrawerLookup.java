package com.syaru.ae2craftingoptimizer.compat.machines;

import appeng.api.stacks.AEItemKey;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawer;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup;

/**
 * In the Forge adapter slot zero is virtual. Subsequent slots follow the group's accessible
 * indices, which may change even during the same tick. Only reject empty/inaccessible drawers
 * and different items. Matching items go through AE2's full NBT, capabilities, simulation and
 * extraction checks. Never expose or mutate the drawer's live prototype.
 */
public final class DrawerLookup {
    private static final String PLATFORM =
            "com.jaquadro.minecraft.storagedrawers.capabilities.PlatformDrawerItemHandler";

    private DrawerLookup() {
    }

    public static boolean platform(Object handler) {
        return PLATFORM.equals(handler.getClass().getName());
    }

    public static boolean excludes(IDrawerGroup group, int slot, AEItemKey wanted) {
        if (slot == 0) {
            return true;
        }
        IDrawer drawer = drawer(group, slot);
        return drawer != null && (absent(drawer, wanted) || drawer.getAttributes().isSuspended());
    }

    /** {@link #excludes} of Storage Drawers before 12.14, whose drawers are never suspended. */
    public static boolean excludesEarly(IDrawerGroup group, int slot, AEItemKey wanted) {
        if (slot == 0) {
            return true;
        }
        IDrawer drawer = drawer(group, slot);
        return drawer != null && absent(drawer, wanted);
    }

    /** The drawer behind {@code slot}, or null where the handler itself has to answer. */
    private static IDrawer drawer(IDrawerGroup group, int slot) {
        int[] access = group.getAccessibleDrawerSlots();
        return slot < 1 || slot > access.length || access[slot - 1] < 0 ? null : group.getDrawer(access[slot - 1]);
    }

    private static boolean absent(IDrawer drawer, AEItemKey wanted) {
        return !drawer.isEnabled() || drawer.isEmpty() || !drawer.getStoredItemPrototype().is(wanted.getItem())
                || drawer.getStoredItemCount() == 0;
    }

    /** Optional projection of a Storage Drawers handler. A positive answer is a definite miss. */
    public interface Peek {
        boolean aco$excludes(int slot, AEItemKey wanted);
    }
}
