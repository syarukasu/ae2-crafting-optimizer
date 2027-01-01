package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.stacks.AEItemKey;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.ItemSlots;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemHandlerHelper;

/**
 * Where the items of several copies end up in the slots of one machine, told before any goes in. AE2's push per copy puts
 * one item after the other into the first slots that take it, and an empty slot belongs to the item that comes first: the
 * slots are counted through the same way, as many copies at once as the slots in turn have room for. Each item then goes in
 * with one insert per slot, into the very slots AE2 fills.
 */
final class SlotPlan {
    private static final int EMPTY = -1;
    private static final int OTHER = -2;
    private static final int UNASKED = -1;
    private ItemSlots slots;
    private Place[] places = new Place[0];
    private Item[] items = new Item[0];
    private long copies;
    private boolean part;
    private int emptied;

    /** The copies {@code into} takes the items of, at most {@code want}, or {@link SureFill#UNTOLD}. */
    long plan(CopyInputs inputs, ItemSlots into, long want) {
        begin(inputs, into);
        while (copies < want && !part) {
            long more = together(want - copies);
            if (more < 0L) {
                break;
            }
            if (more == 0L) {
                one();
            }
            copies += Math.max(1L, more);
        }
        for (Item item : items) {
            copies = item.vast ? SureFill.UNTOLD : copies;
        }
        return copies;
    }

    /** The copies planned for last. */
    long copies() {
        return copies;
    }

    /** Whether the last copy finds room for a part of its items only. */
    boolean inPart() {
        return part;
    }

    /** The item that finds no more room, or -1. */
    int emptied() {
        return emptied;
    }

    /** Puts what the copies have of item {@code what}, their key {@code key}, into its slots; what went in. */
    long fill(int key, AEItemKey what) {
        long went = 0L;
        for (int slot = 0; slot < places.length; slot++) {
            Place place = places[slot];
            if (place.owner == key && place.put > 0) {
                went += place.put - slots.insertItem(slot, what.toStack(place.put), false).getCount();
            }
        }
        return went;
    }

    private void begin(CopyInputs inputs, ItemSlots into) {
        slots = into;
        copies = 0L;
        part = false;
        emptied = -1;
        int count = 0;
        for (int key = 0; key < inputs.size(); key++) {
            count += inputs.key(key) instanceof AEItemKey ? 1 : 0;
        }
        items = new Item[count];
        for (int key = inputs.size() - 1; key >= 0; key--) {
            if (inputs.key(key) instanceof AEItemKey what) {
                items[--count] = item(key, what, inputs.amount(key));
            }
        }
        places = new Place[into.getSlots()];
        for (int slot = 0; slot < places.length; slot++) {
            places[slot] = place(into.getStackInSlot(slot));
        }
    }

    private static Item item(int key, AEItemKey what, long amount) {
        return new Item(key, amount, what.toStack(Integer.MAX_VALUE));
    }

    private Place place(ItemStack held) {
        if (held.isEmpty()) {
            return new Place(EMPTY);
        }
        for (Item item : items) {
            if (ItemHandlerHelper.canItemStacksStack(held, item.offer)) {
                return new Place(item.key);
            }
        }
        return new Place(OTHER);
    }

    /** Copies that go whole into the slots their items are in already; 0 if the next needs another slot, -1 if it finds none. */
    private long together(long want) {
        long more = want;
        for (Item item : items) {
            Place place = next(item);
            if (place == null) {
                emptied = item.key;
                return -1L;
            }
            more = Math.min(more, place.owner == item.key ? place.left / item.amount : 0L);
        }
        for (Item item : items) {
            places[item.front].take(more * item.amount);
        }
        return more;
    }

    /** One copy, item after item, each into the next slots that take it. */
    private void one() {
        for (Item item : items) {
            long need = item.amount;
            Place place = next(item);
            while (need > 0L && place != null) {
                place.claim(item);
                need -= place.take(Math.min(need, place.left));
                place = next(item);
            }
            if (need > 0L) {
                part = true;
                emptied = item.key;
            }
        }
    }

    /** The first slot with room for {@code item}, or null: no slot before it gets any again. */
    private Place next(Item item) {
        while (item.front < places.length) {
            if (room(places[item.front], item) > 0) {
                return places[item.front];
            }
            item.front++;
            item.room = UNASKED;
        }
        return null;
    }

    private int room(Place place, Item item) {
        if (place.owner == item.key) {
            place.left = place.left == UNASKED ? ask(item) : place.left;
            return place.left;
        }
        if (place.owner != EMPTY) {
            return 0;
        }
        item.room = item.room == UNASKED ? ask(item) : item.room;
        return item.room;
    }

    private int ask(Item item) {
        int takes = Integer.MAX_VALUE - slots.insertItem(item.front, item.offer, true).getCount();
        item.vast |= takes == Integer.MAX_VALUE;
        return takes;
    }

    /** One slot: the key of the item in it, the room left for that, and what the copies put into it. */
    private static final class Place {
        private int owner;
        private int left = UNASKED;
        private int put;

        Place(int owner) {
            this.owner = owner;
        }

        /** An empty slot belongs to {@code item} from now on. */
        void claim(Item item) {
            if (owner == EMPTY) {
                owner = item.key;
                left = item.room;
            }
        }

        long take(long amount) {
            left -= (int) amount;
            put += (int) amount;
            return amount;
        }
    }

    /** One item of the copy: the first slot that may still take it, and what it takes of it while it is empty. */
    private static final class Item {
        private final int key;
        private final long amount;
        private final ItemStack offer;
        private int front;
        private int room = UNASKED;
        /** Whether a slot took all an insert can count. */
        private boolean vast;

        Item(int key, long amount, ItemStack offer) {
            this.key = key;
            this.amount = amount;
            this.offer = offer;
        }
    }
}
