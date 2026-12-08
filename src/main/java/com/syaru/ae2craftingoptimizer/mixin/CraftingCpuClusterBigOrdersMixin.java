package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.KeyCounter;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import com.syaru.ae2craftingoptimizer.big.BigOrderTicker;
import com.syaru.ae2craftingoptimizer.big.BigOrders;
import com.syaru.ae2craftingoptimizer.big.OrderStack;
import com.syaru.ae2craftingoptimizer.big.WindowHost;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * S1-b: an AE2 CPU carries big orders, saves them with its job, and counts as busy while it has any,
 * so AE2 does not hand it to other requests between two windows.
 */
@Mixin(value = CraftingCPUCluster.class, remap = false)
public abstract class CraftingCpuClusterBigOrdersMixin implements BigOrderHolder, WindowHost {
    @Unique
    private final OrderStack aco$orders = new OrderStack(BigOrders.planners(), BigOrders.STEP_BUDGET);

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

    @Inject(method = "isBusy", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$busyWithOrders(CallbackInfoReturnable<Boolean> cir) {
        if (!aco$orders.isEmpty()) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"), require = 1)
    private void aco$saveOrders(CompoundTag data, CallbackInfo ci) {
        if (!aco$orders.isEmpty()) {
            data.put(OrderStack.TAG, aco$orders.save());
        }
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), require = 1)
    private void aco$loadOrders(CompoundTag data, CallbackInfo ci) {
        aco$orders.load(data);
        BigOrderTicker.register(this);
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
        return ((CraftingCPUCluster) (Object) this).craftingLogic.hasJob();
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

    @Override
    public boolean windowSubmit(ICraftingPlan plan) {
        return submitJob(getGrid(), plan, getSrc(), null).successful();
    }
}
