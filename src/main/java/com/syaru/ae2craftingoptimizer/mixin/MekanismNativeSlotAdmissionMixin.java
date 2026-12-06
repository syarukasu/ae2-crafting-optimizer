package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import mekanism.api.AutomationType;
import mekanism.common.inventory.slot.BasicInventorySlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemHandlerHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BasicInventorySlot.class, remap = false)
public abstract class MekanismNativeSlotAdmissionMixin implements MekanismNativeSlotAccess.Admission {
    @Shadow @Final private BiPredicate<ItemStack, AutomationType> canInsert;
    @Shadow @Final private Predicate<ItemStack> validator;
    @Shadow protected ItemStack current;
    @Shadow public abstract boolean isItemValid(ItemStack stack);
    @Shadow public abstract int getLimit(ItemStack stack);
    @Shadow public abstract int getCount();
    @Shadow public abstract boolean isEmpty();
    @Unique private volatile WeakHashMap<Runnable, Boolean> aco$contentWatches;

    @Override
    public boolean aco$internalOnly() {
        return canInsert == BasicInventorySlot.internalOnly;
    }

    @Override
    public synchronized void aco$watchContents(Runnable listener) {
        if (aco$contentWatches == null) aco$contentWatches = new WeakHashMap<>();
        aco$contentWatches.put(listener, Boolean.TRUE);
    }

    @Override
    public synchronized void aco$unwatchContents(Runnable listener) {
        if (aco$contentWatches == null) return;
        aco$contentWatches.remove(listener);
        if (aco$contentWatches.isEmpty()) aco$contentWatches = null;
    }

    @Inject(method = "onContentsChanged", at = @At("HEAD"), require = 1)
    private void aco$publishContentsChange(CallbackInfo ci) {
        if (aco$contentWatches == null) return;
        Runnable[] listeners;
        synchronized (this) {
            if (aco$contentWatches == null) return;
            listeners = aco$contentWatches.keySet().toArray(Runnable[]::new);
        }
        for (var listener : listeners) listener.run();
    }

    @Override
    public ItemStack aco$inspectInsertion(ItemStack stack) {
        int room = aco$liveInputRoom(stack);
        if (room <= 0) return stack;
        int inserted = Math.min(stack.getCount(), room);
        return stack.copyWithCount(stack.getCount() - inserted);
    }

    @Override
    public int aco$directInputRoom(ItemStack stack) {
        if (MekanismNativeSlotAccess.optimizerEnabled()) {
            if (stack.isEmpty() || !validator.test(stack) || !canInsert.test(stack, AutomationType.EXTERNAL)) return 0;
            int room = getLimit(stack) - getCount();
            if (room <= 0) return 0;
            if ((isEmpty() || ItemHandlerHelper.canItemStacksStack(current, stack)) && room >= stack.getCount()) return room;
            // The installed optimization only terminates fully accepted simulated offers.
            // A partial offer or an unlike occupied slot still runs the native predicates.
        }
        return aco$liveInputRoom(stack);
    }

    @Unique
    private int aco$liveInputRoom(ItemStack stack) {
        if (stack.isEmpty() || validator != BasicInventorySlot.alwaysTrue && !isItemValid(stack)
                || !canInsert.test(stack, AutomationType.EXTERNAL)) return 0;
        int room = getLimit(stack) - getCount();
        return room <= 0 || !isEmpty() && !ItemHandlerHelper.canItemStacksStack(current, stack) ? 0 : room;
    }
}
