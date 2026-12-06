package com.syaru.ae2craftingoptimizer.mixin;

import mekanism.common.lib.inventory.HashedItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = HashedItem.class, remap = false)
public interface HashedItemInvoker {
    @Invoker("<init>")
    static HashedItem aco$create(ItemStack stack, int hash) {
        throw new AssertionError();
    }
}
