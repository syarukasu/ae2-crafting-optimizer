package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.stacks.AEKey;
import appeng.core.sync.packets.CraftingJobStatusPacket;
import appeng.crafting.CraftingLink;
import com.syaru.ae2craftingoptimizer.diagnostics.CraftingOutputTrace;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvancedAeCraftingOutputTraceMixin {
    @Shadow public abstract ICraftingLink getLastLink();

    @Redirect(method = "insert", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/CraftingLink;insert(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J"),
            require = 1)
    private long aco$traceFinalDelivery(CraftingLink link, AEKey key, long amount, Actionable mode) {
        long accepted = link.insert(key, amount, mode);
        if (mode == Actionable.MODULATE) {
            CraftingOutputTrace.delivery(link.getCraftingID(), amount, accepted);
        }
        return accepted;
    }

    @Inject(method = "notifyJobOwner", at = @At("HEAD"), require = 1)
    private void aco$traceJobOutcome(ExecutingCraftingJob job, CraftingJobStatusPacket.Status status, CallbackInfo ci) {
        if (status == CraftingJobStatusPacket.Status.FINISHED || status == CraftingJobStatusPacket.Status.CANCELLED) {
            ICraftingLink link = getLastLink();
            if (link != null) {
                CraftingOutputTrace.outcome(link.getCraftingID(), status == CraftingJobStatusPacket.Status.FINISHED);
            }
        }
    }
}
