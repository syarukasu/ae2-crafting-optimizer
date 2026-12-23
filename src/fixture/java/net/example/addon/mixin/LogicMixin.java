package net.example.addon.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Set;
import net.example.addon.ForcedPlan;
import net.example.addon.JobView;
import net.example.addon.Seen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * As add-ons hook AE2's CPU logic: items a player brings to a craft started without them (ExtendedAE Plus), state kept
 * from the submit to the end (AE2 Crafting Priority), an end hook over the tasks (AppliedE), the job read by others.
 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class LogicMixin implements JobView {
    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    private ListCraftingInventory inventory;

    @Unique
    private KeyCounter addon$byHand = new KeyCounter();

    @Shadow
    private void finishJob(boolean success) {
        throw new AssertionError();
    }

    @Override
    public ExecutingCraftingJob addon$job() {
        return job;
    }

    @Override
    public void addon$finish(boolean success) {
        finishJob(success);
    }

    @Override
    public long addon$awaitedByHand() {
        return addon$byHand.size();
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"))
    private void addon$submitted(IGrid grid, ICraftingPlan plan, IActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        Seen.CALLS.add("submit " + cir.getReturnValue().successful());
        if (cir.getReturnValue().successful() && plan instanceof ForcedPlan forced) {
            addon$byHand = forced.byHand();
        }
    }

    @Inject(method = "insert", at = @At("RETURN"), cancellable = true)
    private void addon$takeByHand(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        long more = Math.min(amount - cir.getReturnValue(), addon$byHand.get(what));
        if (job != null && more > 0) {
            if (type == Actionable.MODULATE) {
                addon$byHand.remove(what, more);
                addon$byHand.removeZeros();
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

    @Inject(method = "getAllItems", at = @At("TAIL"))
    private void addon$allItems(KeyCounter out, CallbackInfo ci) {
        out.addAll(addon$byHand);
    }

    @Inject(method = "finishJob", at = @At("HEAD"))
    private void addon$finishing(boolean success, CallbackInfo ci) {
        Seen.CALLS.add("finishing " + success);
    }

    @Inject(method = "finishJob", at = @At("TAIL"))
    private void addon$finished(boolean success, CallbackInfo ci) {
        Seen.CALLS.add("finished " + success);
    }
}
