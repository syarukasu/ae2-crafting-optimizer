package com.syaru.ae2craftingoptimizer.mekanism;

import java.util.List;
import java.util.function.Supplier;
import mekanism.api.Action;
import mekanism.api.inventory.IInventorySlot;
import mekanism.api.inventory.IMekanismInventory;
import mekanism.common.capabilities.holder.IHolder;
import mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder;
import mekanism.common.capabilities.resolver.manager.ItemHandlerManager;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

public final class MekanismNativeSlotAccess {
    public static final Object USE_NATIVE_PERMISSION = new Object();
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
        return slotAt(holder.getInventorySlots(side), index);
    }

    public static IInventorySlot slotAt(List<IInventorySlot> slots, int index) {
        return index >= 0 && index < slots.size() ? slots.get(index) : null;
    }

    public interface Face {
        IInventorySlot aco$selectInputSlot(Direction side, int index);
        default Object aco$tryFactoryInputSlot(TileEntityMekanism factory, Direction side, int index) {
            return USE_NATIVE_PERMISSION;
        }
    }

    public interface Receiver {
        ItemHandlerManager aco$verifiedItemManager();
        default Direction aco$cachedDirection() { return null; }
    }

    public interface Manager {
        IHolder aco$itemHolder();
    }

    /** Attached only at the original factory inventory-helper call site. */
    public record FactoryFacing(TileEntityMekanism factory, Supplier<Direction> nativeFacing) implements Supplier<Direction> {
        @Override public Direction get() { return nativeFacing.get(); }
    }
}
