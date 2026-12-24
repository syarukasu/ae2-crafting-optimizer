package com.syaru.ae2craftingoptimizer.runtime.target;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEItemKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.ItemStackHandler;

/** What one slot takes, read from an item handler: a stack, or more where the handler names and takes more. */
public final class SlotRoomsCases {
    private SlotRoomsCases() {
    }

    public static void run() {
        slots(new Shelf(64, false), 64, 16);
        slots(new Shelf(40, true), 64, 16);
        slots(new Shelf(1_000, false), 64, 16);
        slots(new Shelf(1_000, true), 1_000, 1_000);
        check(SlotRooms.own("unknown").of(AEItemKey.of(Items.STONE)) == 64L,
                "an unknown target: a stack");
    }

    private static void slots(Shelf shelf, long stone, long pearls) {
        shelf.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 5));
        ForgeSlots slots = new ForgeSlots();
        slots.read(shelf);
        long first = slots.of(AEItemKey.of(Items.STONE));
        long second = slots.of(AEItemKey.of(Items.ENDER_PEARL));
        check(first == stone && second == pearls, "slots of " + shelf.limit + ": " + first + ", " + second);
        check(shelf.getStackInSlot(1).isEmpty() && shelf.getStackInSlot(0).getCount() == 5, "asking inserts nothing");
    }

    /** Three slots of {@link #limit} items, by the item's stack size or, {@link #deep}, not. */
    private static final class Shelf extends ItemStackHandler {
        private final int limit;
        private final boolean deep;

        Shelf(int limit, boolean deep) {
            super(3);
            this.limit = limit;
            this.deep = deep;
        }

        @Override
        public int getSlotLimit(int slot) {
            return limit;
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return deep ? limit : super.getStackLimit(slot, stack);
        }
    }
}
