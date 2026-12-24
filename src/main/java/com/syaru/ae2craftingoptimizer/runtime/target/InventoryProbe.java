package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.blockentity.misc.InscriberBlockEntity;
import appeng.recipes.handlers.InscriberRecipe;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.filter.IAEItemFilter;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/** Read-only queries for the concrete AE2 inventory, with no cached slot state. */
public interface InventoryProbe {
    IAEItemFilter aco$slotFilter();

    /** Same slot order as InternalInventoryIterator, including stacks whose count changed in place. */
    static boolean empty(NonNullList<ItemStack> stacks) {
        for (int slot = 0; slot < stacks.size(); slot++) {
            ItemStack stack = stacks.get(slot);
            if (stack != ItemStack.EMPTY && !stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** Only the two audited inscriber filters treat slot one as an unconditional internal output. */
    static boolean knownOutput(IAEItemFilter filter) {
        if (filter == null) {
            return false;
        }
        return filter.getClass() == InscriberBlockEntity.BaseFilter.class
                || "com.glodblock.github.extendedae.common.me.InscriberThread$BaseFilter".equals(filter.getClass().getName());
    }

    /**
     * On simulation AE2 returns its argument, EMPTY, or a new stack. The known filters do not touch
     * the argument. Only a cached task can skip the initial copy. A partial fit still means false.
     */
    static boolean canSimulate(InscriberRecipe task, AppEngInternalInventory output) {
        return task != null && task.getClass() == InscriberRecipe.class
                && output.getClass() == AppEngInternalInventory.class
                && output instanceof InventoryProbe probe && knownOutput(probe.aco$slotFilter());
    }

    static boolean simulatedFit(ItemStack result, AppEngInternalInventory output) {
        return output.insertItem(1, result, true).isEmpty();
    }
}
