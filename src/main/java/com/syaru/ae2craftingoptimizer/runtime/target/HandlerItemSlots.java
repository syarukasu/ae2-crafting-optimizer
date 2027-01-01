package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import com.google.common.primitives.Ints;
import java.util.function.ToLongFunction;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/** The slots behind a face whose handler is no more than its machine's own slots and what its cover lets through. */
public final class HandlerItemSlots implements ItemSlots {
    private final IItemHandler handler;
    private final ToLongFunction<AEItemKey> rooms;

    public HandlerItemSlots(IItemHandler handler) {
        this(handler, null);
    }

    /** {@code rooms}: what those of the slots that take something in have room for; null where each of them may. */
    public HandlerItemSlots(IItemHandler handler, ToLongFunction<AEItemKey> rooms) {
        this.handler = handler;
        this.rooms = rooms;
    }

    /** As AE2's {@code ExternalStorageFacade} inserts an item. */
    @Override
    public long insert(AEItemKey what, long amount, Actionable mode) {
        int asked = Ints.saturatedCast(amount);
        ItemStack offer = what.toStack(asked);
        ItemStack left = offer;
        int count = handler.getSlots();
        for (int slot = 0; slot < count && !left.isEmpty(); slot++) {
            left = handler.insertItem(slot, left, mode == Actionable.SIMULATE);
        }
        return left == offer ? 0L : asked - left.getCount();
    }

    @Override
    public long room(AEItemKey what) {
        if (rooms != null) {
            return rooms.applyAsLong(what);
        }
        ItemStack kind = what.getReadOnlyStack();
        long room = 0L;
        int count = handler.getSlots();
        for (int slot = 0; slot < count; slot++) {
            ItemStack held = handler.getStackInSlot(slot);
            long free = (long) handler.getSlotLimit(slot) - held.getCount();
            if (free > 0L && (held.isEmpty() || ItemHandlerHelper.canItemStacksStack(held, kind))) {
                room += free;
            }
        }
        return room;
    }

    @Override
    public int getSlots() {
        return handler.getSlots();
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return handler.getStackInSlot(slot);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        return handler.insertItem(slot, stack, simulate);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        return handler.extractItem(slot, amount, simulate);
    }

    @Override
    public int getSlotLimit(int slot) {
        return handler.getSlotLimit(slot);
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return handler.isItemValid(slot, stack);
    }
}
