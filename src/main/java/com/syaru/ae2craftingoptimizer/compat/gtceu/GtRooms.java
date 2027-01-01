package com.syaru.ae2craftingoptimizer.compat.gtceu;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableItemStackHandler;
import com.gregtechceu.gtceu.api.transfer.fluid.CustomFluidTank;
import com.syaru.ae2craftingoptimizer.runtime.target.HandlerItemSlots;
import com.syaru.ae2craftingoptimizer.runtime.target.ItemSlots;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;

/**
 * The slots and tanks of a GTCEu machine that take something in through one of its faces: those of the traits that show
 * themselves there and take input; its outputs show beside them, and take nothing. What they hold tells how much more goes
 * in at most. Only slots and tanks of the platform's own are told of, which hold no more than they say.
 */
final class GtRooms {
    private static final ClassValue<Boolean> ITEM_TRAITS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return GtFaceState.owner(type, "insertItem") == NotifiableItemStackHandler.class
                    && GtFaceState.owner(type, "getStackInSlot") == NotifiableItemStackHandler.class
                    && GtFaceState.owner(type, "getSlotLimit") == NotifiableItemStackHandler.class;
        }
    };
    private static final ClassValue<Boolean> SLOTS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return GtFaceState.owner(type, "insertItem") == ItemStackHandler.class
                    && GtFaceState.owner(type, "getStackInSlot") == ItemStackHandler.class && limited(type);
        }
    };
    private static final ClassValue<Boolean> FLUID_TRAITS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return GtFaceState.owner(type, "fill") == NotifiableFluidTank.class
                    && GtFaceState.owner(type, "getFluidInTank") == NotifiableFluidTank.class
                    && GtFaceState.owner(type, "getTankCapacity") == NotifiableFluidTank.class;
        }
    };
    private static final ClassValue<Boolean> TANKS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            Class<?> fills = GtFaceState.owner(type, "fill");
            return (fills == FluidTank.class || fills == CustomFluidTank.class)
                    && GtFaceState.owner(type, "getCapacity") == FluidTank.class;
        }
    };
    /** Null where the face shows slots, or tanks, that may take more than they say. */
    private final IItemHandler[] slots;
    private final CustomFluidTank[] tanks;

    /** The slots as the face shows them, filled without AE2's adapter; null where they are not known. */
    private final ItemSlots view;

    GtRooms(MetaMachine machine, Direction face) {
        List<IItemHandler> shown = slots(machine, face);
        List<CustomFluidTank> fluids = tanks(machine, face);
        this.slots = shown == null ? null : shown.toArray(IItemHandler[]::new);
        this.tanks = fluids == null ? null : fluids.toArray(CustomFluidTank[]::new);
        IItemHandler items = slots == null ? null : machine.getItemHandlerCap(face, true);
        this.view = items == null ? null : new HandlerItemSlots(items, this::room);
    }

    private static List<IItemHandler> slots(MetaMachine machine, Direction face) {
        List<IItemHandler> items = new ArrayList<>();
        boolean plain = GtFaceState.owner(machine.getClass(), "getItemHandlerCap") == MetaMachine.class;
        for (MachineTrait trait : machine.getTraits()) {
            if (trait instanceof IItemHandler && trait.hasCapability(face)) {
                plain &= trait instanceof NotifiableItemStackHandler slots && add(slots, items);
            }
        }
        return plain ? items : null;
    }

    private static List<CustomFluidTank> tanks(MetaMachine machine, Direction face) {
        List<CustomFluidTank> fluids = new ArrayList<>();
        boolean plain = GtFaceState.owner(machine.getClass(), "getFluidHandlerCap") == MetaMachine.class;
        for (MachineTrait trait : machine.getTraits()) {
            if (trait instanceof IFluidHandler && trait.hasCapability(face)) {
                plain &= trait instanceof NotifiableFluidTank tank && add(tank, fluids);
            }
        }
        return plain ? fluids : null;
    }

    private static boolean add(NotifiableItemStackHandler trait, List<IItemHandler> into) {
        if (trait.canCapInput()) {
            into.add(trait.storage);
        }
        return ITEM_TRAITS.get(trait.getClass()) && SLOTS.get(trait.storage.getClass());
    }

    private static boolean add(NotifiableFluidTank trait, List<CustomFluidTank> into) {
        boolean plain = FLUID_TRAITS.get(trait.getClass());
        for (CustomFluidTank tank : trait.getStorages()) {
            plain &= TANKS.get(tank.getClass());
            if (trait.canCapInput()) {
                into.add(tank);
            }
        }
        return plain;
    }

    /** Whether the slots of {@code type} hold no more than {@code getSlotLimit} says. */
    private static boolean limited(Class<?> type) {
        try {
            for (Class<?> at = type; at != ItemStackHandler.class; at = at.getSuperclass()) {
                if (declares(at, "getStackLimit")) {
                    return false;
                }
            }
            return true;
        } catch (LinkageError unknown) {
            return false;
        }
    }

    private static boolean declares(Class<?> type, String name) {
        for (var method : type.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    ItemSlots slots() {
        return view;
    }

    long room(AEItemKey what) {
        if (slots == null) {
            return Long.MAX_VALUE;
        }
        ItemStack kind = what.getReadOnlyStack();
        long room = 0L;
        for (IItemHandler handler : slots) {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack held = handler.getStackInSlot(slot);
                long free = (long) handler.getSlotLimit(slot) - held.getCount();
                if (free > 0L && (held.isEmpty() || ItemHandlerHelper.canItemStacksStack(held, kind))) {
                    room += free;
                }
            }
        }
        return room;
    }

    /** Whether {@code what} is in a tank that takes something in and none of those is empty. */
    boolean seated(AEFluidKey what) {
        boolean held = false;
        for (int i = 0; tanks != null && i < tanks.length; i++) {
            if (tanks[i].isEmpty()) {
                return false;
            }
            held |= what.matches(tanks[i].getFluid());
        }
        return held;
    }

    long room(AEFluidKey what) {
        if (tanks == null) {
            return Long.MAX_VALUE;
        }
        long room = 0L;
        for (CustomFluidTank tank : tanks) {
            int free = tank.getCapacity() - tank.getFluidAmount();
            if (free > 0 && (tank.isEmpty() || what.matches(tank.getFluid()))) {
                room += free;
            }
        }
        return room;
    }
}
