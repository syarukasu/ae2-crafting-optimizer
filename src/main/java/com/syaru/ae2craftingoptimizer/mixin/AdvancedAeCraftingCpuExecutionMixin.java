package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.optimization.SingleCraftingProviderExecution;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AdvancedAE owns scheduling, stock, power, job accounting, and notifications. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvancedAeCraftingCpuExecutionMixin {
    @Shadow private ExecutingCraftingJob job;

    @Inject(method = "executeCrafting(ILappeng/me/service/CraftingService;"
            + "Lappeng/api/networking/energy/IEnergyService;Lnet/minecraft/world/level/Level;)I",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$leaveExactJobsToTheirOwner(int grant, CraftingService service, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        if (SingleCraftingProviderExecution.isOwnedByExactExecution(job)) {
            cir.setReturnValue(0);
        }
    }

    @Redirect(method = "executeCrafting(ILappeng/me/service/CraftingService;"
            + "Lappeng/api/networking/energy/IEnergyService;Lnet/minecraft/world/level/Level;)I",
            at = @At(value = "INVOKE", target = "Lappeng/api/networking/crafting/ICraftingProvider;"
                    + "pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"),
            require = 0)
    private boolean aco$pushOrdinaryPattern(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        return SingleCraftingProviderExecution.push(provider, pattern, inputs);
    }
}
