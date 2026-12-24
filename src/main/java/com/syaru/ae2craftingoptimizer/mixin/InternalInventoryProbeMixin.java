package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.inventories.InternalInventory;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.filter.IAEItemFilter;
import com.syaru.ae2craftingoptimizer.runtime.target.InventoryProbe;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Specialize the inherited default for this implementation only. Subclasses keep their own iterator. */
@Mixin(value = AppEngInternalInventory.class, remap = false)
public abstract class InternalInventoryProbeMixin implements InternalInventory, InventoryProbe {
    @Shadow
    @Final
    private NonNullList<ItemStack> stacks;
    @Shadow
    private IAEItemFilter filter;

    @Override
    public IAEItemFilter aco$slotFilter() {
        return filter;
    }

    @Override
    public boolean isEmpty() {
        Object inventory = this;
        return inventory.getClass() == AppEngInternalInventory.class ? InventoryProbe.empty(stacks) : !iterator().hasNext();
    }
}
