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
 * a handler that names such a limit. The handler is looked up at the first question; a copy of one item asks none.
 */
final class ForgeSlots implements SlotRooms {
    /** What a slot holds of any item unless its handler names more. */
    private static final int USUAL = 64;
    private BlockEntity block;
    private Direction face;
    /** Null without a handler, or when no slot names more than the usual. */
    private IItemHandler deep;
    private int limit;

    /** The slots behind {@code nextFace} of {@code nextBlock}, looked up when first asked for. */
    ForgeSlots bind(BlockEntity nextBlock, Direction nextFace) {
        block = nextBlock;
        face = nextFace;
        deep = null;
        limit = 0;
        return this;
    }

    @Override
    public long of(AEItemKey item) {
        if (block != null) {
            look();
        }
        long stack = CopyInputs.stackSize(item);
        IItemHandler slots = deep;
        return slots == null || limit <= stack ? stack : Math.max(stack, most(slots, item));
    }

    private void look() {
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
        deep = limit > USUAL ? handler : null;
    }

    /** The most one slot takes of {@code item} now; a slot that takes its handler's limit ends the search. */
    private long most(IItemHandler slots, AEItemKey item) {
        ItemStack offer = item.toStack(Integer.MAX_VALUE);
        int most = 0;
        for (int slot = 0; slot < slots.getSlots() && most < limit; slot++) {
            most = Math.max(most, Integer.MAX_VALUE - slots.insertItem(slot, offer, true).getCount());
        }
        return most;
    }
}
