package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.syaru.ae2craftingoptimizer.unified.BigConfirm;
import com.syaru.ae2craftingoptimizer.unified.BigConfirmFlow;
import com.syaru.ae2craftingoptimizer.unified.BigConfirmMenu;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2's craft confirm menu runs an order beyond AE2's int through {@link BigConfirmFlow}: ACO plans it,
 * lists the CPUs that take its exact bytes, and starts it as one unified job. Orders of AE2's own (an
 * int, planned by {@code planJob}) are left to AE2.
 */
@Mixin(value = CraftConfirmMenu.class, remap = false)
public abstract class CraftConfirmMenuBigMixin implements BigConfirmMenu {
    @Shadow
    private ICraftingCPU selectedCpu;

    @Unique
    private BigConfirm aco$order;

    @Override
    public void aco$begin(BigConfirm order) {
        aco$order = order;
        BigConfirmFlow.begin((CraftConfirmMenu) (Object) this, order);
    }

    @Inject(method = "planJob", at = @At("HEAD"), require = 1)
    private void aco$leaveToAe2(AEKey what, int amount, CalculationStrategy strategy,
            CallbackInfoReturnable<Boolean> cir) {
        BigConfirmFlow.end(aco$order);
        aco$order = null;
    }

    @Inject(method = {"broadcastChanges", "m_38946_"}, at = @At("RETURN"), require = 1)
    private void aco$showExactPlan(CallbackInfo ci) {
        if (aco$order != null) {
            BigConfirmFlow.poll((CraftConfirmMenu) (Object) this, aco$order);
        }
    }

    @Inject(method = "startJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$startExactPlan(CallbackInfo ci) {
        if (aco$order != null) {
            BigConfirmFlow.start((CraftConfirmMenu) (Object) this, aco$order, selectedCpu);
            ci.cancel();
        }
    }

    @Inject(method = "replan", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$replanExact(CallbackInfo ci) {
        if (aco$order != null) {
            BigConfirmFlow.replan((CraftConfirmMenu) (Object) this, aco$order);
            ci.cancel();
        }
    }

    @Inject(method = "goBack", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$backWithExactAmount(CallbackInfo ci) {
        if (aco$order != null) {
            BigConfirmFlow.back((CraftConfirmMenu) (Object) this, aco$order);
            ci.cancel();
        }
    }

    @Inject(method = "cpuMatches", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$exactCpuFit(ICraftingCPU cpu, CallbackInfoReturnable<Boolean> cir) {
        if (aco$order != null) {
            cir.setReturnValue(BigConfirmFlow.fits(cpu, aco$order));
        }
    }

    @Inject(method = {"removed", "m_6877_"}, at = @At("HEAD"), require = 1)
    private void aco$stopPlanning(Player player, CallbackInfo ci) {
        BigConfirmFlow.end(aco$order);
    }
}
