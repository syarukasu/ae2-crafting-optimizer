package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.machines.HandlerSlots;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.lowdragmc.mbd2.common.trait.item.ItemHandlerList", remap = false)
public abstract class HandlerSlotsMixin {
    @Shadow
    @Final
    private IItemHandler[] handlers;

    @Inject(method = "getSlots", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$liveSize(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(HandlerSlots.sum(handlers));
    }
}
