package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.Fronts;
import com.syaru.ae2craftingoptimizer.unified.front.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import java.math.BigInteger;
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

/**
 * An Advanced AE (and AQE) quantum computer runs any number of v3 jobs beside its own sub-CPU jobs, each
 * with the cluster's co-processors as each sub-CPU has them; the v3 jobs reserve its storage exactly, so
 * its remaining storage (and what AE2 sees free) leaves them out. Its cancels cancel the v3 jobs too and
 * then run on, so Advanced AE's own sub-CPU cleanup is never skipped;
 * the jobs are saved with the cluster. A standard craft keeps Advanced AE's sub-CPU as its face (its
 * logic fronts the v3 job), so the sub-CPU counts its storage and shows it in Advanced AE's menus. What its ACO
 * orders await reaches the crafting service where Advanced AE reports its sub-CPUs' jobs ({@code QuantumWaits}), so an
 * order that awaits emitted items runs here too.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster", remap = false)
public abstract class AdvCraftingCpuClusterUnifiedMixin implements UnifiedHost {
    @Unique
    private final ClusterJobs aco$jobs = ClusterJobs.quantum();

    @Unique
    private long aco$waitStamp;

    @Shadow
    private long remainingStorage;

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

    @Shadow
    public abstract void recalculateRemainingStorage();

    @Shadow
    @Final
    private HashMap<UUID, AdvCraftingCPU> activeCpus;

    /**
     * Advanced AE recounts its remaining storage (from which AE2 picks it for a job of its own): the v3
     * jobs' reservations are taken out too. AQE replaces this count with its exact ledger, which merges
     * the v3 reservations itself ({@code AcoV5.clusterReservations}).
     */
    @Inject(method = "recalculateRemainingStorage", at = @At("TAIL"), require = 1)
    private void aco$reserveV3(CallbackInfo ci) {
        remainingStorage = Math.max(0L, remainingStorage - aco$jobs.engine().accounting().reservedTotal()
                .min(BigInteger.valueOf(Long.MAX_VALUE)).longValue());
    }

    @Inject(method = "cancelJobs", at = @At("HEAD"), require = 1)
    private void aco$cancelAllV3(CallbackInfo ci) {
        UnifiedJobs.cancel(this);
    }

    /**
     * The v3 job of {@code id} is cancelled, and Advanced AE's own {@code cancelJob} always runs on: its
     * sub-CPU of that id, if any, is killed, marked for deletion and its storage recounted. The sub-CPU's
     * {@code cancel} finds the job already gone ({@link UnifiedJobs#cancel(UnifiedHost, UUID)} is idempotent).
     */
    @Inject(method = "cancelJob", at = @At("HEAD"), require = 1)
    private void aco$cancelV3(UUID id, CallbackInfo ci) {
        UnifiedJobs.cancel(this, id);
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
        return false;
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
        for (AdvCraftingCPU cpu : activeCpus.values()) {
            StandardFront front = Fronts.frontOf(cpu.craftingLogic, jobId);
            if (front != null) {
                return front;
            }
        }
        return null;
    }

    @Override
    public void aco$capacityChanged() {
        recalculateRemainingStorage();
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

    @Override
    public boolean aco$ordersOnCluster() {
        return true;
    }
}
