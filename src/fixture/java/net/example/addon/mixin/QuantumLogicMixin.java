package net.example.addon.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import net.example.addon.Seen;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An add-on's state on a quantum computer's crafts, from the submit to the end. */
@Mixin(value = AdvCraftingCPULogic.class, remap = false)
public abstract class QuantumLogicMixin {
    @Inject(method = "trySubmitJob", at = @At("RETURN"))
    private void addon$submitted(IGrid grid, ICraftingPlan plan, IActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        Seen.CALLS.add("submit " + cir.getReturnValue().successful());
    }

    @Inject(method = "finishJob", at = @At("TAIL"))
    private void addon$finished(boolean success, CallbackInfo ci) {
        Seen.CALLS.add("finished " + success);
    }
}
