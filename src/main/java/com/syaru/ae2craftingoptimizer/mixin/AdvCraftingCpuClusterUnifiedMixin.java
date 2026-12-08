package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.execution.CraftingSubmitResult;
import com.syaru.ae2craftingoptimizer.unified.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSlot;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * An Advanced AE (and AQE) quantum computer runs one v3 job with its whole capacity and co-processors,
 * only while it has no sub-CPU jobs; while it has v3 work it takes no new jobs and reports no free
 * storage. Its cancels cancel the v3 job; the job is saved with the cluster.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster", remap = false)
public abstract class AdvCraftingCpuClusterUnifiedMixin implements UnifiedHost {
    @Unique
    private final UnifiedSlot aco$slot = new UnifiedSlot();

    @Shadow
    @Final
    private HashMap<UUID, AdvCraftingCPU> activeCpus;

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
    public abstract Level getLevel();

    @Shadow
    public abstract IActionSource getSrc();

    @Shadow
    public abstract void markDirty();

    @Inject(method = "submitJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$refuseWhileV3(IGrid grid, ICraftingPlan plan, IActionSource src,
            ICraftingRequester requester, CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        if (aco$slot.busy()) {
            cir.setReturnValue(CraftingSubmitResult.CPU_BUSY);
        }
    }

    @Inject(method = "getAvailableStorage", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$noStorageWhileV3(CallbackInfoReturnable<Long> cir) {
        if (aco$slot.busy()) {
            cir.setReturnValue(0L);
        }
    }

    @Inject(method = "cancelJobs", at = @At("HEAD"), require = 1)
    private void aco$cancelAllV3(CallbackInfo ci) {
        UnifiedJobs.cancel(this);
    }

    @Inject(method = "cancelJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$cancelV3(UUID id, CallbackInfo ci) {
        if (UnifiedJobs.cancel(this, id)) {
            ci.cancel();
        }
    }

    /**
     * The CPU's blocks are broken apart ({@code breakCluster}, not a chunk unload, which only drops the
     * live job and keeps its saved state): the v3 job is cancelled, held items return to the network and
     * what it cannot take goes to the return store at once.
     */
    @Inject(method = "breakCluster", at = @At("HEAD"), require = 1)
    private void aco$returnOnBreak(CallbackInfo ci) {
        UnifiedJobs.onClusterBroken(this);
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"), require = 1)
    private void aco$saveV3(CompoundTag data, CallbackInfo ci) {
        aco$slot.write(data);
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), require = 1)
    private void aco$loadV3(CompoundTag data, CallbackInfo ci) {
        if (aco$slot.read(data)) {
            UnifiedTicker.register(this);
        }
    }

    @Override
    public UnifiedSlot aco$slot() {
        return aco$slot;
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
        return !activeCpus.isEmpty();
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
    public long aco$freeBytes() {
        return getAvailableStorage();
    }

    @Override
    public void aco$markDirty() {
        markDirty();
    }
}
