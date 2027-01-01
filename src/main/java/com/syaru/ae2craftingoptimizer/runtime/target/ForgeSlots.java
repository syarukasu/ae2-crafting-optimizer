package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEItemKey;
import appeng.capabilities.Capabilities;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;

/**
 * The slots of the platform's item handler AE2 inserts into on one face of a block. Most hold a stack. Some hold more (a
 * drawer, a machine whose slots a stack size mod enlarged), which only a simulated insert into a slot tells: asked only of
 * a handler that names such a limit. A slot that holds more than an int is asked of the integration that knows it ({@link
 * LongSlots}), once a simulated insert went in as far as the handler counts; where it does not say, the insert's answer
 * stands. The handler is looked up at the first question; a copy of one item asks none.
 */
final class ForgeSlots implements SlotRooms {
    /** What a slot holds of any item unless its handler names more. */
    private static final int USUAL = 64;
    private static final int UNREAD = -1;
    private BlockEntity block;
    private Direction face;
    /** The handler whatever its slots hold, known already or looked up when first asked for; null without one. */
    private IItemHandler all;
    /** The most a slot of it names; {@link #UNREAD} before the first question. */
    private int limit;
    /** The item asked about last, and what one slot takes of it, until something goes in. */
    private AEItemKey last;
    private long most;

    /** The slots behind {@code nextFace} of {@code nextBlock}, {@code items} or, without them, looked up when first asked for. */
    ForgeSlots bind(BlockEntity nextBlock, Direction nextFace, ItemSlots items) {
        block = nextBlock;
        face = nextFace;
        last = null;
        all = items;
        limit = nextBlock != null || items != null ? UNREAD : 0;
        return this;
    }

    @Override
    public long of(AEItemKey item) {
        if (last != item) {
            most = ask(item);
            last = item;
        }
        return most;
    }

    @Override
    public void filled() {
        last = null;
    }

    private long ask(AEItemKey item) {
        long stack = CopyInputs.stackSize(item);
        IItemHandler slots = deep();
        boolean usual = slots == null || limit <= stack && LongSlots.Source.get() == null;
        return usual ? stack : Math.max(stack, most(slots, item));
    }

    /**
     * The least of the first {@code sharing} empty slots that take {@code item}: each of the items has one of them. With fewer
     * such slots, what fits on top of {@code item} in a slot that has it, which no other item can take, and no more than an
     * empty slot takes, so that no item uses up two of them. Nothing here is long: {@link #COUNTED}.
     */
    @Override
    public long sure(AEItemKey item, int sharing) {
        LongSlots longs = LongSlots.Source.get();
        IItemHandler slots = deep();
        return longs == null || slots == null ? COUNTED : sure(slots, item.toStack(Integer.MAX_VALUE), sharing, longs);
    }

    /**
     * AE2's insert goes through the slots in their order: within the room of the first slot that takes the item, one insert
     * ends where one insert after the other does.
     */
    @Override
    public long onTop(AEItemKey item) {
        look();
        IItemHandler slots = all;
        ItemStack offer = item.toStack(Integer.MAX_VALUE);
        for (int slot = 0; slots != null && slot < slots.getSlots(); slot++) {
            long room = room(slots, slot, offer, LongSlots.Source.get());
            if (room > 0L) {
                return slots.getStackInSlot(slot).isEmpty() ? 0L : room;
            }
        }
        return 0L;
    }

    private static long sure(IItemHandler slots, ItemStack offer, int sharing, LongSlots longs) {
        long least = Long.MAX_VALUE;
        long own = 0L;
        int empty = 0;
        boolean told = false;
        for (int slot = 0; slot < slots.getSlots() && empty < sharing; slot++) {
            long room = room(slots, slot, offer, longs);
            told |= room > Integer.MAX_VALUE;
            if (!slots.getStackInSlot(slot).isEmpty()) {
                own = Math.max(own, room);
            } else if (room > 0L) {
                least = Math.min(least, room);
                empty++;
            }
        }
        long sure = empty == sharing ? least : Math.min(own, least);
        return told ? sure : COUNTED;
    }
    /** The handler if a slot of it names more than the usual, else null. */
    private IItemHandler deep() {
        look();
        return limit > USUAL ? all : null;
    }

    private void look() {
        if (limit != UNREAD) {
            return;
        }
        limit = 0;
        if (all != null) {
            block = null;
            read(all);
            return;
        }
        LazyOptional<IItemHandler> items = block.getCapability(Capabilities.STORAGE, face).isPresent() ? LazyOptional.empty()
                : block.getCapability(ForgeCapabilities.ITEM_HANDLER, face);
        block = null;
        if (items.isPresent()) {
            read(items.orElseThrow(IllegalStateException::new));
        }
    }

    /** The slots of {@code handler}, whose limits stand for the tick. */
    void read(IItemHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            limit = Math.max(limit, handler.getSlotLimit(slot));
        }
        all = handler;
    }

    /**
     * The most one slot takes of {@code item} now; a slot that takes its handler's limit ends the search, or none where a
     * later one may take more than the handler can say.
     */
    private long most(IItemHandler slots, AEItemKey item) {
        ItemStack offer = item.toStack(Integer.MAX_VALUE);
        LongSlots longs = LongSlots.Source.get();
        long enough = longs == null ? limit : Long.MAX_VALUE;
        long most = 0L;
        for (int slot = 0; slot < slots.getSlots() && most < enough; slot++) {
            most = Math.max(most, room(slots, slot, offer, longs));
        }
        return most;
    }
    /**
     * What slot {@code slot} takes of {@code offer}, an int of an item, now: what a simulated insert says, or what {@code
     * longs} says of a slot that took all its handler can count.
     */
    private static long room(IItemHandler slots, int slot, ItemStack offer, LongSlots longs) {
        int took = offer.getCount() - slots.insertItem(slot, offer, true).getCount();
        boolean all = took > 0 && took >= Math.min(slots.getSlotLimit(slot), offer.getMaxStackSize());
        return all && longs != null ? Math.max(took, longs.room(slots, slot, offer)) : took;
    }}
