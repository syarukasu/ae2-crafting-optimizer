package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingJobAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingLogicAccess;
import com.syaru.ae2craftingoptimizer.access.PhysicalCraftingCpuOwner;
import com.syaru.ae2craftingoptimizer.engine.Ae2CraftingPlanSidecars;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobLedger;
import com.syaru.ae2craftingoptimizer.engine.VmCalculatedCraftingPlan;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeWideSubmission;
import com.syaru.ae2craftingoptimizer.integration.Ae2BigCraftingExecutionManager;
import net.minecraft.nbt.CompoundTag;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false, priority = 1300)
public abstract class AdvancedAeWideLogicMixin implements ExactCraftingLogicAccess {
    @Shadow @Final AdvCraftingCPU cpu;
    @Shadow private ExecutingCraftingJob job;
    @Shadow public abstract appeng.api.networking.crafting.ICraftingLink getLastLink();
    @Unique private CompoundTag aco$unreadWideJob;

    @Override public boolean aco$hasUnreadExactJob() { return aco$unreadWideJob != null; }

    @Override @Invoker("finishJob")
    public abstract void aco$finishExactJob(boolean successful);

    @Inject(method = "trySubmitJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$guardWideProjection(IGrid grid, ICraftingPlan plan, IActionSource source,
            ICraftingRequester requester, CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        var exact = Ae2CraftingPlanSidecars.bigInteger(plan).orElse(null);
        if (aco$hasUnreadExactJob()) {
            cir.setReturnValue(CraftingSubmitResult.CPU_BUSY);
        } else if ((exact != null && !exact.fitsStandardLongExecution())
                || Ae2CraftingPlanSidecars.metadata(plan).orElse(null) instanceof VmCalculatedCraftingPlan) {
            // The authorized AdvancedAE and AQE paths both pass their own ordinary plan facade.
            cir.setReturnValue(CraftingSubmitResult.INCOMPLETE_PLAN);
        }
    }

    @Inject(method = "trySubmitJob", at = @At(value = "FIELD",
            target = "Lnet/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic;job:Lnet/pedroksl/advanced_ae/common/logic/ExecutingCraftingJob;",
            opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER), require = 1, allow = 1)
    private void aco$installWideJob(IGrid grid, ICraftingPlan plan, IActionSource source,
            ICraftingRequester requester, CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        var pending = AdvancedAeWideSubmission.current();
        if (pending == null || pending.facade() != plan) return;
        var owner = (PhysicalCraftingCpuOwner) (Object) cpu;
        pending.assign(owner);
        if (!((Object) job instanceof ExactCraftingJobAccess exact)) {
            throw new IllegalStateException("AdvancedAE exact-job access is missing");
        }
        exact.aco$installExactState(pending.plan());
    }

    @Inject(method = "tickCraftingLogic", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$leaveWideTickToReceipts(IEnergyService energy, CraftingService service, CallbackInfo ci) {
        if (aco$hasUnreadExactJob()) {
            ci.cancel();
            return;
        }
        if ((Object) job instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob()) {
            Ae2BigCraftingExecutionManager.register((PhysicalCraftingCpuOwner) (Object) cpu);
            if (getLastLink().isCanceled()) aco$requestWideCancellation(exact);
            ci.cancel();
        }
    }

    @Inject(method = "insert", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$leaveWideInsertToReceipts(AEKey key, long amount, Actionable mode,
            CallbackInfoReturnable<Long> cir) {
        if (aco$hasUnreadExactJob() || (Object) job instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob()) {
            cir.setReturnValue(0L);
        }
    }

    @Inject(method = "getPendingOutputs", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$projectWidePending(AEKey key, CallbackInfoReturnable<Long> cir) {
        if ((Object) job instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob()
                && (Object) job instanceof com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess access) {
            var remaining = exact.aco$getExactState().remainingTasks();
            var total = java.math.BigInteger.ZERO;
            for (var task : access.aco$getTasks().keySet()) {
                var count = remaining.get(task.getDefinition());
                if (count == null) continue;
                for (var output : task.getOutputs()) {
                    if (key.equals(output.what())) total = total.add(count.multiply(java.math.BigInteger.valueOf(output.amount())));
                }
            }
            cir.setReturnValue(ExactCraftingJobLedger.saturatedLong(total));
        }
    }

    @Inject(method = "cancel", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$cancelWideJob(CallbackInfo ci) {
        if (aco$hasUnreadExactJob()) {
            ci.cancel();
        } else if ((Object) job instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob()) {
            aco$requestWideCancellation(exact);
            ci.cancel();
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private void aco$requestWideCancellation(ExactCraftingJobAccess exact) {
        var state = exact.aco$getExactState();
        if (state.hasPhysicalExecution()) {
            if (!state.cancellationRequested()) {
                state.requestCancellation();
                cpu.markDirty();
            }
        } else {
            // Native cluster cancellation still references its CPU map after this call.
            // Leave idle collection and deactivation to the normal CPU lifecycle.
            aco$finishExactJob(false);
            cpu.updateOutput(null);
            Ae2BigCraftingExecutionManager.unregister(cpu);
            cpu.markDirty();
        }
    }

    @Inject(method = "writeToNBT", at = @At("RETURN"), require = 1)
    private void aco$writeWideState(CompoundTag data, CallbackInfo ci) {
        if (aco$hasUnreadExactJob()) {
            data.put("job", aco$unreadWideJob.copy());
        } else if ((Object) job instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob()) {
            var tag = data.getCompound("job");
            exact.aco$writeExactState(tag);
            data.put("job", tag);
        }
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), require = 1)
    private void aco$readWideState(CompoundTag data, CallbackInfo ci) {
        aco$unreadWideJob = null;
        var tag = data.getCompound("job");
        if (!tag.contains("acoExactCraftingJob")) return;
        try {
            if (!((Object) job instanceof ExactCraftingJobAccess exact)) {
                throw new IllegalStateException("Saved AdvancedAE exact job lost its native job");
            }
            exact.aco$loadExactState(tag);
            if (!exact.aco$isExactJob()) throw new IllegalArgumentException("Invalid AdvancedAE exact job tag");
            Ae2BigCraftingExecutionManager.register((PhysicalCraftingCpuOwner) (Object) cpu);
        } catch (RuntimeException | LinkageError failure) {
            // Preserve the whole record if its receipt ownership cannot be proven.
            aco$unreadWideJob = tag.copy();
            AE2CraftingOptimizer.LOGGER.error("Saved AdvancedAE exact job is paused before physical resume", failure);
        }
    }
}
