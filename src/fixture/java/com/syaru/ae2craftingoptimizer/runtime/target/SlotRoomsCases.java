package com.syaru.ae2craftingoptimizer.runtime.target;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEItemKey;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;

/**
 * What one slot takes, read from an item handler: a stack, or more where the handler names and takes more; and past an int
 * where an integration knows the slot ({@link LongSlots}), else what the handler says.
 */
public final class SlotRoomsCases {
    /** The most an int handler shows of a slot, as Bigger Stacks Long's do. */
    private static final int WINDOW = 1_073_741_823;
    private static final long MAX = Long.MAX_VALUE;
    private static final List<Item> KINDS = List.of(Items.STONE, Items.IRON_INGOT, Items.STICK);

    private SlotRoomsCases() {
    }

    public static void run() {
        slots(new Shelf(64, false), 64, 16);
        slots(new Shelf(40, true), 64, 16);
        slots(new Shelf(1_000, false), 64, 16);
        slots(new Shelf(1_000, true), 1_000, 1_000);
        check(SlotRooms.own("unknown").of(AEItemKey.of(Items.STONE)) == 64L,
                "an unknown target: a stack");
        try {
            longs();
        } finally {
            LongSlots.Source.install(null);
        }
    }

    /** What the slots of {@code handler} take, as the bulk pushes ask the platform's handler of a block. */
    public static SlotRooms read(IItemHandler handler) {
        ForgeSlots slots = new ForgeSlots();
        slots.read(handler);
        return slots;
    }

    private static void longs() {
        AEItemKey stone = AEItemKey.of(Items.STONE);
        Vault vault = new Vault(MAX, MAX, MAX);
        check(vault.view().of(stone) == WINDOW && vault.view().sure(stone, 2) == SlotRooms.COUNTED,
                "without the integration: what the handler says");
        LongSlots.Source.install(vault);
        check(vault.view().of(stone) == MAX && vault.view().sure(stone, 2) == MAX, "an empty slot takes a long");
        vault.put(0, Items.STONE, 5L).put(1, Items.IRON_INGOT, 7L).put(2, Items.STONE, 3_000_000_000L);
        check(vault.view().of(stone) == MAX - 5L, "less what is in it: " + vault.view().of(stone));
        check(vault.view().sure(stone, 2) == MAX - 5L, "no other item takes the room on top of it");
        check(vault.view().sure(AEItemKey.of(Items.STICK), 2) == SlotRooms.COUNTED, "nowhere to go: nothing long to count");
        slots(new Shelf(1_000, true), 1_000, 1_000);
        slots(new Shelf(64, false), 64, 16);
        raised();
        unknown(stone);
        int batches = 0;
        for (int seed = 0; seed < 60_000; seed++) {
            batches += together(new Random(seed)) ? 1 : 0;
        }
        check(batches > 12_000, "copies of several items go in many at a time: " + batches);
    }

    /** The item's own stack size is as large as the handler's limit: the slot is asked all the same. */
    private static void raised() {
        try {
            Field size = Item.class.getDeclaredField("maxStackSize");
            size.setAccessible(true);
            int before = size.getInt(Items.STONE);
            size.setInt(Items.STONE, WINDOW);
            try {
                // AE2's key reads its stack size when it is made.
                AEItemKey stone = AEItemKey.of(Items.STONE);
                check(stone.getMaxStackSize() == WINDOW, "a stack as large as the window");
                Vault vault = new Vault(MAX);
                LongSlots.Source.install(vault);
                check(vault.view().of(stone) == MAX, "a stack as large as the window hides nothing");
                LongSlots.Source.install(null);
                check(vault.view().of(stone) == WINDOW, "and is all there is without the integration");
            } finally {
                size.setInt(Items.STONE, before);
            }
        } catch (ReflectiveOperationException moved) {
            throw new AssertionError(moved);
        }
    }

    /** Slots the integration does not know, all of them or some. */
    private static void unknown(AEItemKey stone) {
        Vault plain = new Vault(-1L, -1L);
        LongSlots.Source.install(plain);
        check(plain.view().of(stone) == WINDOW && plain.view().sure(stone, 2) == SlotRooms.COUNTED, "unknown slots");
        Vault some = new Vault(-1L, 1L << 40);
        LongSlots.Source.install(some);
        check(some.view().of(stone) == 1L << 40, "the larger of the two: " + some.view().of(stone));
        check(some.view().sure(stone, 2) == WINDOW, "the least of the two: " + some.view().sure(stone, 2));
    }

    /**
     * Copies of up to three items beside each other in random slots: as many as {@link CopyTargets#jointCopies} finds go in
     * whole, whatever each took first. Whether it was more than one.
     */
    private static boolean together(Random random) {
        long[] limits = new long[1 + random.nextInt(6)];
        for (int slot = 0; slot < limits.length; slot++) {
            limits[slot] = random.nextInt(4) == 0 ? -1L : random.nextBoolean() ? MAX : 1L << 32 + random.nextInt(31);
        }
        Vault vault = new Vault(limits);
        for (int slot = 0; slot < limits.length; slot++) {
            vault.refused[slot] = random.nextInt(4) == 0 ? KINDS.get(random.nextInt(3)) : null;
            if (random.nextInt(3) == 0) {
                long most = limits[slot] < 0L ? WINDOW : limits[slot];
                vault.put(slot, KINDS.get(random.nextInt(3)), 1L + (random.nextLong() >>> 1 + random.nextInt(60)) % most);
            }
        }
        LongSlots.Source.install(vault);
        CopyInputs copy = new CopyInputs();
        int kinds = 2 + random.nextInt(2);
        for (int i = 0; i < kinds; i++) {
            copy.add(AEItemKey.of(KINDS.get(i)), 1L + random.nextInt(1_000));
        }
        CopyTargets targets = new CopyTargets(copy);
        targets.reset();
        long ask = Math.min(copy.maxCopies(), 1L + (random.nextLong() >>> 1 + random.nextInt(62)));
        long joint = ask;
        for (int i = 0; i < kinds; i++) {
            ForgeSlots slots = vault.view();
            long fit = vault.insert(KINDS.get(i), copy.request(i, ask, slots), false);
            joint = Math.min(joint, targets.jointCopies(0, i, fit, true, slots));
        }
        for (int i = 0; i < kinds && joint > 0L; i++) {
            long amount = joint * copy.amount(i);
            check(vault.insert(KINDS.get(i), amount, true) == amount, joint + " copies fit beside each other in " + vault);
        }
        return joint > 1L;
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

    /** Slots that hold longs behind a handler that shows a {@link #WINDOW}, and what the integration says of them. */
    private static final class Vault implements IItemHandler, LongSlots {
        /** The most each slot holds; negative for one the integration does not know, which holds a window. */
        private final long[] limits;
        private final Item[] kinds;
        private final long[] counts;
        /** An item each slot does not take more of, or null. */
        private final Item[] refused;

        Vault(long... limits) {
            this.limits = limits;
            this.kinds = new Item[limits.length];
            this.counts = new long[limits.length];
            this.refused = new Item[limits.length];
        }

        Vault put(int slot, Item kind, long count) {
            kinds[slot] = kind;
            counts[slot] = count;
            return this;
        }

        ForgeSlots view() {
            ForgeSlots view = new ForgeSlots();
            view.read(this);
            return view;
        }

        private long free(int slot, Item kind) {
            boolean takes = refused[slot] != kind && (counts[slot] == 0L || kinds[slot] == kind);
            return takes ? (limits[slot] < 0L ? WINDOW : limits[slot]) - counts[slot] : 0L;
        }

        /** As AE2's storage over such a handler inserts a long: slot after slot, each as far as it goes. */
        long insert(Item kind, long amount, boolean execute) {
            long done = 0L;
            for (int slot = 0; slot < limits.length && done < amount; slot++) {
                long part = Math.min(amount - done, free(slot, kind));
                done += part;
                if (execute && part > 0L) {
                    put(slot, kind, counts[slot] + part);
                }
            }
            return done;
        }

        @Override
        public long room(IItemHandler handler, int slot, ItemStack offer) {
            return handler != this || limits[slot] < 0L ? UNKNOWN : free(slot, offer.getItem());
        }

        @Override
        public int getSlots() {
            return limits.length;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return counts[slot] == 0L ? ItemStack.EMPTY : new ItemStack(kinds[slot], (int) Math.min(counts[slot], WINDOW));
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            check(simulate, "asking inserts nothing");
            long most = counts[slot] == 0L ? WINDOW : Integer.MAX_VALUE;
            long took = Math.min(Math.min(stack.getCount(), most), free(slot, stack.getItem()));
            return stack.copyWithCount(stack.getCount() - (int) took);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            throw new AssertionError("asking takes nothing");
        }

        @Override
        public int getSlotLimit(int slot) {
            return WINDOW;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return true;
        }

        @Override
        public String toString() {
            return Arrays.toString(limits) + " with " + Arrays.toString(kinds) + Arrays.toString(counts)
                    + " refusing " + Arrays.toString(refused);
        }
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
