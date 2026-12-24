package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.unified.plan.NormalOrders;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A normal order's plan from the DAG VM ({@link NormalOrders}), branched in {@code beginCraftingCalculation} just
 * before AE2 makes its {@code CraftingCalculation}: AE2's argument checks and every HEAD hook of other mods (InsaneAE
 * flushes pending patterns there) have run. No mixin is put on AE2's planning classes themselves; an order the VM does
 * not stand for goes on through AE2's own method unchanged.
 */
@Mixin(value = CraftingService.class, remap = false)
public abstract class CraftingServicePlanMixin {
    @Shadow
    @Final
    private IGrid grid;

    @Inject(method = "beginCraftingCalculation", cancellable = true, require = 1,
            at = @At(value = "NEW", target = "appeng/crafting/CraftingCalculation"))
    private void aco$planOnVm(Level level, ICraftingSimulationRequester requester, AEKey what, long amount,
            CalculationStrategy strategy, CallbackInfoReturnable<Future<ICraftingPlan>> cir) {
        Future<ICraftingPlan> planned = NormalOrders.begin(
                new NormalOrders.Request(grid, level, requester, new GenericStack(what, amount)), strategy);
        if (planned != null) {
            cir.setReturnValue(planned);
        }
    }
}
