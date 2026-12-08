package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.runtime.BatchExecutor;
import com.syaru.ae2craftingoptimizer.runtime.CpuPushGuard;
import com.syaru.ae2craftingoptimizer.runtime.TaskGate;
import java.util.Iterator;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** M4: task gate and pass compression around the Advanced AE CPU's executeCrafting. */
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

    @Inject(method = "executeCrafting", at = @At("HEAD"), require = 1)
    private void aco$passStart(int maxPatterns, CraftingService crafting, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        aco$gate.begin(this, inventory, crafting::getProviders);
    }

    /** Ordinal 0 is the task loop's {@code it.next()}; the provider and output loops come later. */
    @Redirect(method = "executeCrafting",
            at = @At(value = "INVOKE", target = "Ljava/util/Iterator;next()Ljava/lang/Object;", ordinal = 0),
            require = 1)
    private Object aco$nextTask(Iterator<?> tasks) {
        return aco$gate.next(tasks);
    }

    @Inject(method = "executeCrafting", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$passEnd(int maxPatterns, CraftingService crafting, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        int extra = BatchExecutor.finishPass(aco$gate, maxPatterns, cir.getReturnValueI(), energy);
        if (extra > 0) {
            cir.setReturnValue(cir.getReturnValueI() + extra);
        }
    }

    /** Every provider push of the pass goes through the v3 TickGuardState (watchdog guard). */
    @Redirect(method = "executeCrafting",
            at = @At(value = "INVOKE", target = "Lappeng/api/networking/crafting/ICraftingProvider;"
                    + "pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"),
            require = 1)
    private boolean aco$guardedPush(ICraftingProvider provider, IPatternDetails details, KeyCounter[] inputs) {
        return aco$pushGuard.push(provider, details, inputs);
    }
}
