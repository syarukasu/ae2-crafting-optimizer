package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.Fronts;
import com.syaru.ae2craftingoptimizer.unified.front.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * An AE2 crafting CPU runs one v3 job at a time ({@link ClusterJobs#cpu}): busy for AE2 while it has v3
 * work, the job saved with the CPU (and restored when the CPU re-forms from its core's saved state).
 */
@Mixin(value = CraftingCPUCluster.class, remap = false)
public abstract class CraftingCpuClusterUnifiedMixin implements UnifiedHost {
    @Unique
    private final ClusterJobs aco$jobs = ClusterJobs.cpu();

    @Unique
    private long aco$waitStamp;

    @Shadow
    @Final
    public CraftingCpuLogic craftingLogic;

    @Shadow
    public abstract boolean isActive();

    @Shadow
    public abstract boolean isDestroyed();

    @Shadow
    public abstract IGrid getGrid();

    @Shadow
    public abstract long getAvailableStorage();

    @Shadow
    public abstract int getCoProcessors();

    @Shadow
    public abstract CpuSelectionMode getSelectionMode();

    @Shadow
    public abstract Level getLevel();

    @Shadow
    public abstract IActionSource getSrc();

    @Shadow
    public abstract void markDirty();

    @Inject(method = "isBusy", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$busyWithV3(CallbackInfoReturnable<Boolean> cir) {
        if (aco$jobs.busy()) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "submitJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$refuseWhileV3(IGrid grid, ICraftingPlan plan, IActionSource src,
            ICraftingRequester requester, CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        if (aco$jobs.busy()) {
            cir.setReturnValue(CraftingSubmitResult.CPU_BUSY);
        }
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"), require = 1)
    private void aco$saveV3(CompoundTag data, CallbackInfo ci) {
        aco$jobs.write(data);
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), require = 1)
    private void aco$loadV3(CompoundTag data, CallbackInfo ci) {
        if (aco$jobs.read(data)) {
            UnifiedTicker.register(this);
        }
    }

    @Override
    public ClusterJobs aco$jobs() {
        return aco$jobs;
    }

    @Override
    public boolean aco$cpuGone() {
        return isDestroyed();
    }

    @Override
    public boolean aco$cpuActive() {
        return isActive() && getGrid() != null && getLevel() != null;
    }

    @Override
    public boolean aco$ownJobs() {
        return craftingLogic.hasJob();
    }

    @Override
    public IGrid aco$grid() {
        return getGrid();
    }

    @Override
    public Level aco$level() {
        return getLevel();
    }

    @Override
    public IActionSource aco$src() {
        return getSrc();
    }

    @Override
    public int aco$coProcessors() {
        return getCoProcessors();
    }

    @Override
    public CpuSelectionMode aco$selectionMode() {
        return getSelectionMode();
    }

    @Override
    public long aco$freeBytes() {
        return getAvailableStorage();
    }

    @Override
    public void aco$markDirty() {
        markDirty();
    }

    @Override
    public StandardFront aco$frontOf(UUID jobId) {
        return Fronts.frontOf(craftingLogic, jobId);
    }

    @Override
    public boolean aco$waitsChanged(long stamp) {
        boolean changed = stamp != aco$waitStamp;
        aco$waitStamp = stamp;
        return changed;
    }

    @Override
    public boolean aco$reportsOrderWaits() {
        return true;
    }
}
