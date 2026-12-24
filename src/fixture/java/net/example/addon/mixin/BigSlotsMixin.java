package net.example.addon.mixin;

import mekanism.common.inventory.slot.BasicInventorySlot;
import net.example.addon.BigSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What Bigger Stacks makes of Mekanism's slots: a limit of 64 becomes the largest stack size of any item. */
@Mixin(value = BasicInventorySlot.class, remap = false)
public abstract class BigSlotsMixin {
    @Inject(method = "getLimit", at = @At("RETURN"), cancellable = true)
    private void largest(CallbackInfoReturnable<Integer> limit) {
        if (limit.getReturnValueI() == 64) {
            limit.setReturnValue(BigSlots.largest);
        }
    }
}
