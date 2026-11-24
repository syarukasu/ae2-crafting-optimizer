package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.CraftingLogicTransactionAccess;
import com.syaru.ae2craftingoptimizer.optimization.CountedCraftingDispatch;
import com.syaru.ae2craftingoptimizer.optimization.SingleCraftingProviderExecution;
import com.syaru.ae2craftingoptimizer.optimization.TransactionalCraftingExecutorV2;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Single entry for AE2 dispatch. The CPU retains inventory, grants and completion. */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicCountedTransferMixin {
    @Shadow private ExecutingCraftingJob job;
    @Unique private boolean aco$countedTransferFaulted;
    @Unique private boolean aco$dispatching;

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$dispatchCrafting(int grant, CraftingService service, IEnergyService energy,
            Level level, CallbackInfoReturnable<Integer> cir) {
        if (aco$countedTransferFaulted || aco$dispatching) {
            cir.setReturnValue(0);
            return;
        }
        if (SingleCraftingProviderExecution.isOwnedByExactExecution(job)) {
            // The exact tick path owns this job and has its own receipt lifecycle.
            cir.setReturnValue(0);
            return;
        }
        var access = this instanceof CraftingLogicTransactionAccess owner ? owner : null;
        aco$dispatching = true;
        try {
            int accepted = TransactionalCraftingExecutorV2.tryExecute(this, grant, service, energy, level);
            if (accepted == TransactionalCraftingExecutorV2.NOT_HANDLED) {
                accepted = aco$tryCounted(grant, service, energy, level, access);
            }
            if (accepted != CountedCraftingDispatch.NOT_HANDLED) {
                cir.setReturnValue(accepted);
            }
        } finally {
            aco$dispatching = false;
        }
    }

    @Unique
    private int aco$tryCounted(int grant, CraftingService service, IEnergyService energy,
            Level level, CraftingLogicTransactionAccess access) {
        try {
            return CountedCraftingDispatch.execute(this, grant, service, energy, level);
        } catch (RuntimeException | LinkageError failure) {
            aco$countedTransferFaulted = true;
            if (access != null) {
                access.aco$getCraftingOwner().aco$markCraftingOwnerDirty();
            }
            throw failure;
        }
    }

    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;"
                    + "pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"),
            require = 0)
    private boolean aco$pushOrdinaryPattern(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        return SingleCraftingProviderExecution.push(provider, pattern, inputs);
    }

    @Inject(method = "writeToNBT", at = @At("RETURN"), require = 1)
    private void aco$saveCountedFault(CompoundTag tag, CallbackInfo ci) {
        if (aco$countedTransferFaulted) tag.putBoolean("acoCountedTransferFaulted", true);
        else tag.remove("acoCountedTransferFaulted");
    }

    @Inject(method = "readFromNBT", at = @At("RETURN"), require = 1)
    private void aco$loadCountedFault(CompoundTag tag, CallbackInfo ci) {
        aco$countedTransferFaulted = tag.getBoolean("acoCountedTransferFaulted");
    }

    @Inject(method = "finishJob", at = @At("HEAD"), require = 1)
    private void aco$clearCountedFault(boolean successful, CallbackInfo ci) {
        aco$countedTransferFaulted = false;
    }
}
