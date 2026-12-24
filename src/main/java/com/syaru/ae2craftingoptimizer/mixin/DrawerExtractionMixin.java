package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import com.syaru.ae2craftingoptimizer.compat.machines.DrawerLookup;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The normal AE2 handler logic still performs every possible transfer. */
@Mixin(targets = "appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade", remap = false)
public abstract class DrawerExtractionMixin {
    @Inject(method = "extractFromHandler", at = @At("HEAD"), cancellable = true, require = 0)
    private static void aco$skipMissingDrawer(IItemHandler handler, int slot, AEItemKey key,
            int amount, Actionable mode, CallbackInfoReturnable<Integer> cir) {
        if (handler instanceof DrawerLookup.Peek peek && peek.aco$excludes(slot, key)) {
            cir.setReturnValue(0);
        }
    }
}
