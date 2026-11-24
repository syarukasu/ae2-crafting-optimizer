package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.optimization.SingleCraftingProviderExecution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** AdvancedAE owns scheduling, stock, power, job accounting, and notifications. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvancedAeCraftingCpuExecutionMixin {
    @Redirect(method = "executeCrafting(ILappeng/me/service/CraftingService;"
            + "Lappeng/api/networking/energy/IEnergyService;Lnet/minecraft/world/level/Level;)I",
            at = @At(value = "INVOKE", target = "Lappeng/api/networking/crafting/ICraftingProvider;"
                    + "pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"),
            require = 0)
    private boolean aco$pushOrdinaryPattern(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        return SingleCraftingProviderExecution.push(provider, pattern, inputs);
    }
}
