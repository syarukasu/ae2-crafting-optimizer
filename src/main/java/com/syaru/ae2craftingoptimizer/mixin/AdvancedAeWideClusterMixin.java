package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.execution.CraftingSubmitResult;
import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingJobAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingLogicAccess;
import com.syaru.ae2craftingoptimizer.access.PhysicalCraftingCpuOwner;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.engine.Ae2CraftingPlanSidecars;
import com.syaru.ae2craftingoptimizer.engine.BigIntegerCraftingPlan;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobLedger;
import com.syaru.ae2craftingoptimizer.engine.VmCalculatedCraftingPlan;
import com.syaru.ae2craftingoptimizer.engine.VmPhysicalPlanBinding;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeWideSubmission;
import com.syaru.ae2craftingoptimizer.integration.Ae2BigCraftingExecutionManager;
import com.syaru.ae2craftingoptimizer.integration.ExactBoundaryRoutePreflight;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster;
import net.pedroksl.advanced_ae.common.entities.AdvCraftingBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster", remap = false, priority = 1400)
public abstract class AdvancedAeWideClusterMixin {
    @Shadow @Final private HashMap<UUID, AdvCraftingCPU> activeCpus;
    @Shadow private long remainingStorage;
    @Shadow public abstract Level getLevel();
    @Shadow public abstract boolean isActive();
    @Shadow public abstract void recalculateRemainingStorage();

    @Unique private BigInteger aco$physicalStorage = BigInteger.ZERO;
    @Unique private BigInteger aco$storageMultipliers = BigInteger.ZERO;
    @Unique private Long aco$exactFreeProjection;

    @Inject(method = "addBlockEntity", at = @At("TAIL"), require = 1)
    private void aco$addExactCapacity(AdvCraftingBlockEntity block, CallbackInfo ci) {
        // The cluster accumulates positive part contributions and sums multipliers.
        aco$physicalStorage = aco$physicalStorage.add(BigInteger.valueOf(Math.max(0, block.getStorageBytes())));
        aco$storageMultipliers = aco$storageMultipliers.add(BigInteger.valueOf(Math.max(0, block.getStorageMultiplier())));
        aco$projectFreeCapacity();
    }

    @Inject(method = "recalculateRemainingStorage", at = @At("TAIL"), require = 1)
    private void aco$recountWideReservations(CallbackInfo ci) {
        aco$projectFreeCapacity();
    }

    @Inject(method = "getAvailableStorage", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$readWideCapacity(CallbackInfoReturnable<Long> cir) {
        if (aco$exactFreeProjection != null) cir.setReturnValue(aco$exactFreeProjection);
    }

    @Inject(method = "getRemainingCapacityCPU", at = @At("HEAD"), require = 1)
    private void aco$exposeWideCapacityCpu(CallbackInfoReturnable<AdvCraftingCPU> cir) {
        // The native placeholder constructor reads the field directly.
        if (aco$exactFreeProjection != null) remainingStorage = aco$exactFreeProjection;
    }

    @Unique
    private void aco$projectFreeCapacity() {
        aco$exactFreeProjection = null;
        if (aco$physicalStorage.signum() == 0 || AdvancedAeWideSubmission.belongsToAqe(this)) return;
        var physical = AdvancedAeWideSubmission.capacity(aco$physicalStorage, aco$storageMultipliers, BigInteger.ZERO);
        if (physical.bitLength() > 63 || remainingStorage < 0) {
            aco$exactFreeProjection = ExactCraftingJobLedger.saturatedLong(aco$freeCapacity());
            remainingStorage = aco$exactFreeProjection;
        }
    }

    @Unique
    private BigInteger aco$freeCapacity() {
        BigInteger reserved = BigInteger.ZERO;
        for (var cpu : activeCpus.values()) {
            if ((Object) cpu.craftingLogic instanceof ExactCraftingLogicAccess access
                    && access.aco$hasUnreadExactJob()) return BigInteger.ZERO;
            if (AdvancedAeWideSubmission.hasAqePhysicalJob(cpu.craftingLogic)) return BigInteger.ZERO;
            BigInteger cost = null;
            if ((Object) cpu instanceof PhysicalCraftingCpuOwner owner
                    && owner.aco$getPhysicalJob() instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob()) {
                cost = exact.aco$getExactState().reservedBytes();
            }
            if (cost == null) {
                long nativeCost = cpu.getAvailableStorage();
                if (nativeCost < 0) return BigInteger.ZERO;
                cost = BigInteger.valueOf(nativeCost);
            }
            reserved = reserved.add(cost);
        }
        return AdvancedAeWideSubmission.capacity(aco$physicalStorage, aco$storageMultipliers, reserved);
    }

    @Inject(method = "submitJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$submitWidePlan(IGrid grid, ICraftingPlan offered, IActionSource source,
            ICraftingRequester requester, CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        var current = AdvancedAeWideSubmission.current();
        if (current != null) {
            if (current.owns(this, offered)) return; // private native allocation pass
            if (current.ownsCluster(this)) {
                cir.setReturnValue(CraftingSubmitResult.CPU_BUSY);
                return;
            }
        }
        var metadata = Ae2CraftingPlanSidecars.metadata(offered).orElse(null);
        if (!(metadata instanceof VmCalculatedCraftingPlan)
                && (!(metadata instanceof BigIntegerCraftingPlan candidate) || candidate.fitsStandardLongExecution())) return;
        if (AdvancedAeWideSubmission.belongsToAqe(this)) return;
        if (current != null) {
            cir.setReturnValue(CraftingSubmitResult.CPU_BUSY);
            return;
        }
        if (!(getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread() || !isActive()) {
            cir.setReturnValue(CraftingSubmitResult.CPU_OFFLINE);
            return;
        }
        if (requester != null || offered.simulation() || !ACOConfig.enableExactBigIntegerPhysicalExecution()) {
            cir.setReturnValue(CraftingSubmitResult.INCOMPLETE_PLAN);
            return;
        }
        BigIntegerCraftingPlan exact;
        try {
            exact = VmPhysicalPlanBinding.resolve(offered, grid, level);
            if (exact == null || !exact.validateForSubmission(grid).valid()) {
                cir.setReturnValue(CraftingSubmitResult.INCOMPLETE_PLAN);
                return;
            }
            if (exact.exactBytes().compareTo(aco$freeCapacity()) > 0) {
                cir.setReturnValue(CraftingSubmitResult.CPU_TOO_SMALL);
                return;
            }
            var route = ExactBoundaryRoutePreflight.checkBeforeOwnership(grid, exact, source);
            if (!route.viable()) {
                AE2CraftingOptimizer.LOGGER.warn("Declined an AdvancedAE wide order: {}", route.detail());
                cir.setReturnValue(CraftingSubmitResult.INCOMPLETE_PLAN);
                return;
            }
        } catch (RuntimeException | LinkageError invalidPlan) {
            AE2CraftingOptimizer.LOGGER.warn("Could not authorize an AdvancedAE wide order", invalidPlan);
            cir.setReturnValue(CraftingSubmitResult.INCOMPLETE_PLAN);
            return;
        }
        if (!exact.claimSubmission()) {
            cir.setReturnValue(CraftingSubmitResult.CPU_BUSY);
            return;
        }

        boolean accepted = false;
        try (var pending = new AdvancedAeWideSubmission(this, exact)) {
            try {
                var result = ((AdvCraftingCPUCluster) (Object) this).submitJob(grid, pending.facade(), source, requester);
                if (!result.successful()) {
                    cir.setReturnValue(result);
                    return;
                }
                var owner = pending.assigned();
                if (owner == null || !(owner.aco$getPhysicalJob() instanceof ExactCraftingJobAccess job)
                        || !job.aco$isExactJob() || !activeCpus.containsValue(owner)) {
                    throw new IllegalStateException("Native AdvancedAE did not retain the authorized job");
                }
                owner.aco$markPhysicalOwnerDirty();
                aco$projectFreeCapacity();
                Ae2BigCraftingExecutionManager.register(owner);
                accepted = true;
                cir.setReturnValue(result);
            } catch (RuntimeException | LinkageError failure) {
                var owner = pending.assigned();
                if (owner != null && owner.aco$getPhysicalJob() != null) owner.aco$finishPhysicalJob(false);
                AE2CraftingOptimizer.LOGGER.error("AdvancedAE wide order failed before physical reservation", failure);
                cir.setReturnValue(CraftingSubmitResult.INCOMPLETE_PLAN);
            }
        } finally {
            if (!accepted) exact.releaseSubmissionClaim();
        }
    }
}
