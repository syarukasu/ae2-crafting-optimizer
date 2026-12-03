package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExecutionOwner;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.optimization.SingleCraftingProviderExecution;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AdvancedAE owns scheduling, stock, power, job accounting, and notifications. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false, priority = 900)
public abstract class AdvancedAeCraftingCpuExecutionMixin implements NativeCraftingExecutionOwner {
    @Shadow private ExecutingCraftingJob job;
    @Shadow @Final private ListCraftingInventory inventory;
    @Shadow public abstract ICraftingLink getLastLink();

    @Override
    public Object aco$getExecutingJob() {
        return job;
    }

    @Override
    public ICraftingInventory aco$getCraftingInventory() {
        return inventory;
    }

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$leaveExactJobToItsOwner(int grant, CraftingService service, IEnergyService energy,
            Level level, CallbackInfoReturnable<Integer> cir) {
        if (SingleCraftingProviderExecution.isOwnedByExactExecution(job)) {
            cir.setReturnValue(0);
        }
    }

    // AdvancedAE has no ACO batch continuation. AQE can own its input extraction, and
    // a higher-priority machine handoff can own the ordinary push.
    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;"
                    + "pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"),
            require = 0)
    private boolean aco$pushOrdinaryPattern(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        try (var trace = ProviderTransferTrace.REQUESTED
                ? ProviderTransferTrace.open(this, getLastLink(), provider, pattern) : null) {
            boolean accepted = SingleCraftingProviderExecution.push(provider, pattern, inputs);
            return trace == null ? accepted : trace.finish(accepted);
        }
    }
}
