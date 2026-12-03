package com.syaru.ae2craftingoptimizer.mekanism;

import mekanism.api.Action;
import mekanism.api.inventory.IInventorySlot;
import mekanism.api.inventory.IMekanismInventory;
import mekanism.common.capabilities.holder.IHolder;
import mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder;
import mekanism.common.capabilities.resolver.manager.ItemHandlerManager;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

public final class MekanismNativeSlotAccess {
    private static final ClassValue<Boolean> NATIVE_INSERT = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getInventorySlot", int.class, Direction.class)
                        .getDeclaringClass() == IMekanismInventory.class
                        && type.getMethod("insertItem", int.class, ItemStack.class, Direction.class, Action.class)
                        .getDeclaringClass() == IMekanismInventory.class;
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                return false;
            }
        }
    };

    private MekanismNativeSlotAccess() {}

    public static boolean usesNativeInsert(Class<?> type) { return NATIVE_INSERT.get(type); }

    public static IInventorySlot inputSlot(ConfigInventorySlotHolder holder, Direction side, int index) {
        var slots = holder.getInventorySlots(side);
        return index >= 0 && index < slots.size() ? slots.get(index) : null;
    }

    public interface Face {
        IInventorySlot aco$selectInputSlot(Direction side, int index);
    }

    public interface Receiver {
        ItemHandlerManager aco$verifiedItemManager();
    }

    public interface Manager {
        IHolder aco$itemHolder();
    }
}
