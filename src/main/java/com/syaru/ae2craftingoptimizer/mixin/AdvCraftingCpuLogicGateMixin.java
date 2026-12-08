package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.hooks.ticking.TickHandler;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.runtime.BatchExecutor;
import com.syaru.ae2craftingoptimizer.runtime.CpuPushGuard;
import com.syaru.ae2craftingoptimizer.runtime.TaskGate;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M4: task gate, push guard and pass compression around the Advanced AE CPU's
 * {@code executeCrafting}, without redirecting any call inside it: the task loop's
 * {@code Iterator.next()} and the {@code ICraftingProvider.pushPattern} call stay as compiled, so
 * other mods (AE2 Machines among them) can still redirect or wrap them. The pass is cancelled at its
 * head only when the tick's push budget is spent; otherwise it runs as compiled.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvCraftingCpuLogicGateMixin {
    @Shadow
    @Final
    private ListCraftingInventory inventory;

    @Unique
    private final TaskGate aco$gate = new TaskGate();

    @Unique
    private final CpuPushGuard aco$pushGuard = new CpuPushGuard();

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$passStart(int maxPatterns, CraftingService crafting, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        long tick = TickHandler.instance().getCurrentTick();
        if (!aco$pushGuard.allows(tick)) {
            cir.setReturnValue(0);
            return;
        }
        aco$gate.begin(this, inventory, crafting::getProviders, tick);
        aco$pushGuard.open();
    }

    /** The pass pushes no more patterns than the tick's push budget still allows. */
    @ModifyVariable(method = "executeCrafting", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 1)
    private int aco$budgetedPatterns(int maxPatterns) {
        return aco$pushGuard.clamp(maxPatterns, TickHandler.instance().getCurrentTick());
    }

    @Inject(method = "executeCrafting", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$passEnd(int maxPatterns, CraftingService crafting, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        aco$pushGuard.spent(cir.getReturnValueI());
        int extra = BatchExecutor.finishPass(aco$gate, aco$pushGuard, cir.getReturnValueI(), energy);
        if (extra > 0) {
            cir.setReturnValue(cir.getReturnValueI() + extra);
        }
    }
}
