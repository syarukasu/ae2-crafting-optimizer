package net.example.addon.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Set;
import net.example.addon.ForcedPlan;
import net.example.addon.Seen;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An add-on's state on a quantum computer's crafts, from the submit to the end. */
@Mixin(value = AdvCraftingCPULogic.class, remap = false)
public abstract class QuantumLogicMixin {
    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    @Final
    private ListCraftingInventory inventory;

    @Unique
    private KeyCounter addon$byHand = new KeyCounter();

    /** Items a player brings to a craft started without them. */
    @Inject(method = "insert", at = @At("RETURN"), cancellable = true)
    private void addon$takeByHand(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        long more = Math.min(amount - cir.getReturnValue(), addon$byHand.get(what));
        if (job != null && more > 0) {
            if (type == Actionable.MODULATE) {
                addon$byHand.remove(what, more);
                inventory.insert(what, more, type);
            }
            cir.setReturnValue(cir.getReturnValue() + more);
        }
    }

    @Inject(method = "getWaitingFor", at = @At("RETURN"), cancellable = true)
    private void addon$awaited(AEKey what, CallbackInfoReturnable<Long> cir) {
        if (addon$byHand.get(what) > 0) {
            cir.setReturnValue(cir.getReturnValue() + addon$byHand.get(what));
        }
    }

    @Inject(method = "getAllWaitingFor", at = @At("TAIL"))
    private void addon$allAwaited(Set<AEKey> out, CallbackInfo ci) {
        out.addAll(addon$byHand.keySet());
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"))
    private void addon$submitted(IGrid grid, ICraftingPlan plan, IActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        Seen.CALLS.add("submit " + cir.getReturnValue().successful());
        if (plan instanceof ForcedPlan forced) {
            addon$byHand = forced.byHand();
        }
    }

    @Inject(method = "finishJob", at = @At("TAIL"))
    private void addon$finished(boolean success, CallbackInfo ci) {
        Seen.CALLS.add("finished " + success);
    }
}
