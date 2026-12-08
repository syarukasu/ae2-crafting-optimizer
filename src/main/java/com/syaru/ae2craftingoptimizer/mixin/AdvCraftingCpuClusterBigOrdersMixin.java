package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import com.syaru.ae2craftingoptimizer.api.WindowJobs;
import com.syaru.ae2craftingoptimizer.big.BigOrderTicker;
import com.syaru.ae2craftingoptimizer.big.BigOrders;
import com.syaru.ae2craftingoptimizer.big.OrderStack;
import com.syaru.ae2craftingoptimizer.big.WindowHost;
import java.util.HashMap;
import java.util.HashSet;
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
 * S1-b on Advanced AE (and AQE) quantum computers: the cluster carries big orders and runs each window
 * as one of its sub-CPU jobs, next to any other jobs. The window's sub-CPU id is saved with the orders.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster", remap = false)
public abstract class AdvCraftingCpuClusterBigOrdersMixin implements BigOrderHolder, WindowHost, WindowJobs {
    @Unique
    private static final String ACO_WINDOW = "aco:big_window";

    @Unique
    private final OrderStack aco$orders = new OrderStack(BigOrders.planners(), BigOrders.STEP_BUDGET);

    @Unique
    private UUID aco$window;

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
    public abstract Level getLevel();

    @Shadow
    public abstract IActionSource getSrc();

    @Shadow
    public abstract ICraftingSubmitResult submitJob(IGrid grid, ICraftingPlan plan, IActionSource src,
            ICraftingRequester requester);

    @Override
    public OrderStack aco$bigOrders() {
        return aco$orders;
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"), require = 1)
    private void aco$saveOrders(CompoundTag data, CallbackInfo ci) {
        if (!aco$orders.isEmpty()) {
            data.put(OrderStack.TAG, aco$orders.save());
        }
        if (aco$window != null) {
            data.putUUID(ACO_WINDOW, aco$window);
        }
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), require = 1)
    private void aco$loadOrders(CompoundTag data, CallbackInfo ci) {
        aco$orders.load(data);
        aco$window = data.hasUUID(ACO_WINDOW) ? data.getUUID(ACO_WINDOW) : null;
        BigOrderTicker.register(this);
    }

    @Override
    public void aco$jobEnded(UUID id, boolean success) {
        if (!id.equals(aco$window)) {
            return;
        }
        aco$window = null;
        if (success) {
            aco$orders.windowFinished();
        } else {
            aco$orders.cpuCancelled(false);
        }
    }

    @Override
    public boolean windowCpuGone() {
        return isDestroyed();
    }

    @Override
    public boolean windowCpuActive() {
        return isActive() && getGrid() != null && getLevel() != null;
    }

    @Override
    public boolean windowJobRunning() {
        AdvCraftingCPU cpu = aco$window == null ? null : activeCpus.get(aco$window);
        return cpu != null && cpu.craftingLogic.hasJob();
    }

    @Override
    public long windowFreeBytes() {
        return getAvailableStorage();
    }

    @Override
    public KeyCounter windowStock() {
        return getGrid().getStorageService().getCachedInventory();
    }

    @Override
    public ICraftingService windowCrafting() {
        return getGrid().getCraftingService();
    }

    @Override
    public Level windowLevel() {
        return getLevel();
    }

    /** Submits like any job; the new sub-CPU is the window's. */
    @Override
    public boolean windowSubmit(ICraftingPlan plan) {
        HashSet<UUID> before = new HashSet<>(activeCpus.keySet());
        boolean accepted = submitJob(getGrid(), plan, getSrc(), null).successful();
        aco$window = accepted ? (UUID) WindowHost.added(before, activeCpus.keySet()) : null;
        return aco$window != null;
    }
}
