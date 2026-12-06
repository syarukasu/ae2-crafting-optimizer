package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEItemKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = AEItemKey.class, remap = false)
public interface ThunderboltReturnItemKeyInvoker {
    @Invoker("serializeStackCaps")
    static CompoundTag aco$serializeReturnCaps(ItemStack stack) {
        throw new AssertionError();
    }

    @Invoker("of")
    static AEItemKey aco$internReturn(ItemLike item, CompoundTag tag, CompoundTag caps) {
        throw new AssertionError();
    }
}
