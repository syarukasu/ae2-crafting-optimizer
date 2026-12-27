package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.syaru.ae2craftingoptimizer.unified.plan.BigConfirmFlow;
import com.syaru.ae2craftingoptimizer.unified.plan.StartHolds;
import java.util.concurrent.Future;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2's start button on a plan that has to be planned again first ({@link StartHolds}): the menu waits for the new plan as it
 * waited for the first, and starts it as AE2 starts an order asked to start by itself. Closing the menu, going back and
 * planning anew cancel the job the menu waits for, as AE2 does, which gives back what is held.
 */
@Mixin(value = CraftConfirmMenu.class, remap = false)
public abstract class CraftConfirmMenuHoldMixin {
    @Shadow
    private Future<ICraftingPlan> job;
    @Shadow
    private ICraftingPlan result;

    /** The menu starts by itself because of a held order, not because the player asked it to. */
    @Unique
    private boolean aco$startsHeld;

    @Inject(method = "startJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$holdFirst(CallbackInfo ci) {
        CraftConfirmMenu menu = (CraftConfirmMenu) (Object) this;
        Future<ICraftingPlan> again = result == null ? null
                : StartHolds.begin(result, BigConfirmFlow.grid(menu), menu.getActionSource());
        if (again != null) {
            menu.clearError();
            job = again;
            result = null;
            aco$startsHeld = !menu.isAutoStart();
            menu.setAutoStart(true);
            ci.cancel();
        }
    }

    /** Another planning in the same menu is shown before it starts, as it would have been. */
    @Inject(method = "planJob", at = @At("HEAD"), require = 1)
    private void aco$planAnew(AEKey what, int amount, CalculationStrategy strategy, CallbackInfoReturnable<Boolean> cir) {
        if (aco$startsHeld) {
            aco$startsHeld = false;
            ((CraftConfirmMenu) (Object) this).setAutoStart(false);
        }
    }
}