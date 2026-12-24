package com.syaru.ae2craftingoptimizer.compat.mekanism;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.List;
import mekanism.api.inventory.IInventorySlot;
import mekanism.common.inventory.slot.FactoryInputInventorySlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemHandlerHelper;

/**
 * A Mekanism factory's auto-sort ({@code TileEntityFactory.sortInventory}) for contents Mekanism's own cannot count
 * ({@code MekFactorySortMixin}). Mekanism adds the input slots up in an int and deals them out by the item's stack size.
 * With a mod that raises stack sizes (Bigger Stacks, whose slots hold the largest stack size of any item) nine slots hold
 * more than an int, or a slot more than its item's stack size: Mekanism's sort then empties the slots or cuts them down to
 * a stack, and what it cut is gone. This one deals as Mekanism's does (equal shares in whole recipes, the rest a recipe at
 * a time from the first slot, idle processes joining while there are recipes for them), counts in long and by what the
 * slots hold, and sets exactly as many items as it found. Server thread only.
 */
public final class FactorySort {
    private static final FactorySort DEAL = new FactorySort();
    /** The processes the item being dealt goes to. */
    private final IntArrayList mine = new IntArrayList();
    /** The processes dealt already (bit per process). */
    private long dealt;

    private FactorySort() {
    }

    /** What the sort asks a factory. */
    public interface Factory {
        /** The items a recipe of process {@code process} takes from {@code input} at once, at least 1. */
        int aco$needed(int process, ItemStack input, IInventorySlot output, IInventorySlot secondary);

        /** Whether process {@code process} can work on {@code input}. */
        boolean aco$works(int process, ItemStack input, IInventorySlot output, IInventorySlot secondary);
    }

    /** Whether Mekanism's own sort may lose items: a slot over its item's stack size, or more in all than an int. */
    public static boolean uncounted(List<IInventorySlot> inputs) {
        long total = 0L;
        for (int i = 0; i < inputs.size(); i++) {
            ItemStack stack = inputs.get(i).getStack();
            if (!stack.isEmpty() && stack.getCount() > stack.getMaxStackSize()) {
                return inputs.size() <= Long.SIZE;
            }
            total += stack.getCount();
        }
        return total > Integer.MAX_VALUE && inputs.size() <= Long.SIZE;
    }

    /** Sorts {@code inputs}, one per process; {@code outputs} are the processes' output slots, as many for each. */
    public static void sort(Factory factory, List<IInventorySlot> inputs, List<IInventorySlot> outputs) {
        DEAL.dealt = 0L;
        for (int i = 0; i < inputs.size(); i++) {
            if (!inputs.get(i).isEmpty() && (DEAL.dealt & 1L << i) == 0L) {
                DEAL.item(factory, i, inputs, outputs);
            }
        }
        DEAL.mine.clear();
    }

    /** Deals the item of process {@code first}. */
    private void item(Factory factory, int first, List<IInventorySlot> inputs, List<IInventorySlot> outputs) {
        ItemStack kind = inputs.get(first).getStack().copy();
        long total = gather(first, kind, inputs);
        int each = outputs.size() / inputs.size();
        ItemStack all = kind.copyWithCount((int) Math.min(total, Integer.MAX_VALUE));
        int needed = Math.max(1, factory.aco$needed(first, all, outputs.get(first * each), second(outputs, first, each)));
        long recipes = total / needed;
        for (int i = 0; i < inputs.size() && mine.size() < recipes; i++) {
            if (inputs.get(i).isEmpty() && (dealt & 1L << i) == 0L
                    && factory.aco$works(i, kind, outputs.get(i * each), second(outputs, i, each))) {
                take(i);
            }
        }
        if (mine.size() > 1) {
            mine.sort(null);
            deal(inputs, kind, total, needed);
        }
    }

    private static IInventorySlot second(List<IInventorySlot> outputs, int process, int each) {
        return each > 1 ? outputs.get(process * each + 1) : null;
    }

    private void take(int process) {
        mine.add(process);
        dealt |= 1L << process;
    }

    /** The processes that hold {@code kind} already, and how much they hold. */
    private long gather(int first, ItemStack kind, List<IInventorySlot> inputs) {
        mine.clear();
        long total = 0L;
        for (int i = first; i < inputs.size(); i++) {
            ItemStack stack = inputs.get(i).getStack();
            if (!stack.isEmpty() && ItemHandlerHelper.canItemStacksStack(kind, stack)) {
                take(i);
                total += stack.getCount();
            }
        }
        return total;
    }

    /**
     * Equal shares in whole recipes, then what is left a recipe at a time, no share past what a slot takes. Should slots
     * have held more than they take, what is left then goes on top: it was in these slots, so an int holds it.
     */
    private void deal(List<IInventorySlot> inputs, ItemStack kind, long total, int needed) {
        long share = total / mine.size();
        share -= share % needed;
        long left = total - share * mine.size();
        long room = Math.max(0L, inputs.get(mine.getInt(0)).getLimit(kind) - share);
        long part = Math.min(needed, room);
        long over = Math.max(0L, left - part * mine.size());
        left -= over;
        for (int i = 0; i < mine.size(); i++) {
            long more = Math.min(left, part);
            long top = Math.min(over, Integer.MAX_VALUE - share - more);
            left -= more;
            over -= top;
            set(inputs.get(mine.getInt(i)), kind, (int) (share + more + top));
        }
    }

    private static void set(IInventorySlot slot, ItemStack kind, int count) {
        if (slot.getCount() != count) {
            ((FactoryInputInventorySlot) slot).setStackUnchecked(count == 0 ? ItemStack.EMPTY : kind.copyWithCount(count));
        }
    }
}
