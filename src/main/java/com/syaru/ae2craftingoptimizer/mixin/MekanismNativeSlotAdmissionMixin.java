package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import java.util.function.BiPredicate;
import mekanism.api.AutomationType;
import mekanism.common.inventory.slot.BasicInventorySlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemHandlerHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = BasicInventorySlot.class, remap = false)
public abstract class MekanismNativeSlotAdmissionMixin implements MekanismNativeSlotAccess.Admission {
    @Shadow @Final private BiPredicate<ItemStack, AutomationType> canInsert;
    @Shadow protected ItemStack current;
    @Shadow public abstract boolean isItemValid(ItemStack stack);
    @Shadow public abstract int getLimit(ItemStack stack);
    @Shadow public abstract int getCount();
    @Shadow public abstract boolean isEmpty();

    @Override
    public ItemStack aco$inspectInsertion(ItemStack stack) {
        // The predicates and remainder creation are observable. Run them just as the
        // native simulated branch does, without entering the slot's mutation dispatch.
        if (stack.isEmpty() || !isItemValid(stack) || !canInsert.test(stack, AutomationType.EXTERNAL)) return stack;
        int room = getLimit(stack) - getCount();
        if (room <= 0 || !isEmpty() && !ItemHandlerHelper.canItemStacksStack(current, stack)) return stack;
        int inserted = Math.min(stack.getCount(), room);
        return stack.copyWithCount(stack.getCount() - inserted);
    }
}
