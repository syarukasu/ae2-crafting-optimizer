package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.CraftingLogicTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExecutionOwner;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.CountedCraftingDispatch;
import com.syaru.ae2craftingoptimizer.optimization.CraftingProviderAttempt;
import com.syaru.ae2craftingoptimizer.optimization.SingleCraftingProviderExecution;
import com.syaru.ae2craftingoptimizer.optimization.TransactionalCraftingExecutorV2;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shared native CPU entry. Each CPU keeps its own scheduling, grants and accounting. */
@Pseudo
@Mixin(value = CraftingCpuLogic.class, targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic",
        remap = false, priority = 900)
public abstract class CraftingCpuLogicCountedTransferMixin {
    @Unique private boolean aco$countedTransferFaulted;
    @Unique private boolean aco$dispatching;
    @Unique private CraftingProviderAttempt aco$nativeContinuation;
    @Unique private CraftingProviderAttempt.Route aco$nativeRoute;

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$dispatchCrafting(int grant, CraftingService service, IEnergyService energy,
            Level level, CallbackInfoReturnable<Integer> cir) {
        if (aco$countedTransferFaulted || aco$dispatching) {
            cir.setReturnValue(0);
            return;
        }
        aco$nativeContinuation = null;
        aco$nativeRoute = null;
        if (this instanceof NativeCraftingExecutionOwner owner
                && SingleCraftingProviderExecution.isOwnedByExactExecution(owner.aco$getExecutingJob())) {
            // The exact tick path owns this job and has its own receipt lifecycle.
            cir.setReturnValue(0);
            return;
        }
        // AdvancedAE's ordinary loop uses the same callback boundaries. Only AE2 currently
        // provides the existing batch transaction and receipt contract.
        if (!(this instanceof CraftingLogicTransactionAccess access)) return;
        if (!ACOConfig.enableTransactionalBatchingV2() && !ACOConfig.enableCountedProcessingTransfers()) return;
        var attempt = new CraftingProviderAttempt();
        aco$dispatching = true;
        try {
            int accepted = TransactionalCraftingExecutorV2.tryExecute(this, grant, service, energy, level, attempt);
            if (accepted == TransactionalCraftingExecutorV2.NOT_HANDLED) {
                accepted = aco$tryCounted(grant, service, energy, level, access, attempt);
            }
            if (accepted >= 0) {
                cir.setReturnValue(accepted);
            } else if (attempt.hasLiveWork()) {
                aco$nativeContinuation = attempt;
            }
        } finally {
            aco$dispatching = false;
        }
    }

    @Unique
    private int aco$tryCounted(int grant, CraftingService service, IEnergyService energy,
            Level level, CraftingLogicTransactionAccess access, CraftingProviderAttempt attempt) {
        try {
            return CountedCraftingDispatch.execute(this, grant, service, energy, level, attempt);
        } catch (RuntimeException | LinkageError failure) {
            aco$countedTransferFaulted = true;
            access.aco$getCraftingOwner().aco$markCraftingOwnerDirty();
            throw failure;
        }
    }

    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/execution/CraftingCpuHelper;extractPatternInputs("
                    + "Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ICraftingInventory;"
                    + "Lnet/minecraft/world/level/Level;Lappeng/api/stacks/KeyCounter;"
                    + "Lappeng/api/stacks/KeyCounter;)[Lappeng/api/stacks/KeyCounter;"), require = 2)
    private KeyCounter[] aco$extractInputs(IPatternDetails pattern, ICraftingInventory source, Level level,
            KeyCounter outputs, KeyCounter containers) {
        var continuation = aco$nativeContinuation;
        if (continuation == null) {
            return CraftingCpuHelper.extractPatternInputs(pattern, source, level, outputs, containers);
        }
        aco$dispatching = true;
        try {
            var route = continuation.find(pattern);
            if (route != null) {
                if (route.isCountedBlocked()) return null;
                if (route.hasPreparedInputs()) {
                    var extracted = route.extractPreparedInputs(source, outputs);
                    if (extracted != null) return extracted;
                    // The source changed after preview. Let native select a currently usable alternative.
                }
            }
            return CraftingCpuHelper.extractPatternInputs(pattern, source, level, outputs, containers);
        } finally {
            aco$dispatching = false;
        }
    }

    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/me/service/CraftingService;getProviders("
                    + "Lappeng/api/crafting/IPatternDetails;)Ljava/lang/Iterable;"), require = 1)
    private Iterable<ICraftingProvider> aco$continueProviderRoute(CraftingService service, IPatternDetails pattern) {
        aco$nativeRoute = aco$nativeContinuation == null ? null : aco$nativeContinuation.find(pattern);
        var current = service.getProviders(pattern);
        if (aco$nativeRoute == null) return current;
        aco$nativeRoute.useCurrentRoute(current);
        return aco$nativeRoute.nativeProviders();
    }

    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;isBusy()Z"), require = 1)
    private boolean aco$continueProviderAdmission(ICraftingProvider provider) {
        if (aco$nativeContinuation == null) return provider.isBusy();
        aco$dispatching = true;
        try {
            return aco$nativeRoute == null ? provider.isBusy() : aco$nativeRoute.nativeBusy(provider);
        } finally {
            aco$dispatching = false;
        }
    }

    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/energy/IEnergyService;"
                    + "extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"), require = 2)
    private double aco$extractPower(IEnergyService energy, double amount, Actionable mode, PowerMultiplier multiplier) {
        if (aco$nativeContinuation == null) return energy.extractAEPower(amount, mode, multiplier);
        aco$dispatching = true;
        try {
            return energy.extractAEPower(amount, mode, multiplier);
        } finally {
            aco$dispatching = false;
        }
    }

    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;"
                    + "pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"),
            require = 0)
    private boolean aco$pushOrdinaryPattern(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        if (aco$nativeContinuation == null) return SingleCraftingProviderExecution.push(provider, pattern, inputs);
        aco$dispatching = true;
        try {
            boolean accepted = aco$nativeRoute == null ? SingleCraftingProviderExecution.push(provider, pattern, inputs)
                    : aco$nativeRoute.nativePush(provider, pattern, inputs);
            if (accepted) aco$nativeContinuation.afterNativeAcceptance();
            return accepted;
        } finally {
            aco$dispatching = false;
        }
    }

    @Inject(method = "executeCrafting", at = @At("RETURN"), require = 1)
    private void aco$clearNativeContinuation(int grant, CraftingService service, IEnergyService energy,
            Level level, CallbackInfoReturnable<Integer> cir) {
        aco$nativeContinuation = null;
        aco$nativeRoute = null;
    }

    @Inject(method = "writeToNBT", at = @At("RETURN"), require = 1)
    private void aco$saveCountedFault(CompoundTag tag, CallbackInfo ci) {
        if (!(this instanceof CraftingLogicTransactionAccess)) return;
        if (aco$countedTransferFaulted) tag.putBoolean("acoCountedTransferFaulted", true);
        else tag.remove("acoCountedTransferFaulted");
    }

    @Inject(method = "readFromNBT", at = @At("RETURN"), require = 1)
    private void aco$loadCountedFault(CompoundTag tag, CallbackInfo ci) {
        if (!(this instanceof CraftingLogicTransactionAccess)) return;
        aco$countedTransferFaulted = tag.getBoolean("acoCountedTransferFaulted");
    }

    @Inject(method = "finishJob", at = @At("HEAD"), require = 1)
    private void aco$clearCountedFault(boolean successful, CallbackInfo ci) {
        aco$countedTransferFaulted = false;
    }
}
