package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.hooks.ticking.TickHandler;
import com.syaru.ae2craftingoptimizer.runtime.CpuWaitingHost;
import com.syaru.ae2craftingoptimizer.runtime.CpuWaiting;
import com.syaru.ae2craftingoptimizer.runtime.GridWaiting;
import com.syaru.ae2craftingoptimizer.runtime.Jobs;
import com.syaru.ae2craftingoptimizer.unified.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.Fronts;
import com.syaru.ae2craftingoptimizer.unified.HeldReturns;
import com.syaru.ae2craftingoptimizer.unified.OrderWaits;
import com.syaru.ae2craftingoptimizer.unified.ShownLogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** M2: mirrors the AE2 CPU's {@code waitingFor} keys into the server-wide waiting mask. */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicWaitingMixin implements CpuWaitingHost, HeldReturns {
    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    private long lastModifiedOnTick;

    @Shadow
    @Final
    private ListCraftingInventory inventory;

    @Shadow
    @Final
    CraftingCPUCluster cluster;

    @Unique
    private final CpuWaiting aco$waiting = new CpuWaiting();

    @Override
    public CpuWaiting aco$cpuWaiting() {
        return aco$waiting;
    }

    @Override
    public boolean aco$hasJob() {
        return job != null && !((ShownLogic) this).aco$shows();
    }

    @Override
    public boolean aco$awaitsAside() {
        return Fronts.aside((FrontLogic) (Object) this);
    }

    @Override
    public Object aco$job() {
        return aco$hasJob() ? job : null;
    }

    @Shadow
    public abstract long insert(AEKey what, long amount, Actionable type);

    @Override
    public long aco$insert(AEKey what, long amount, Actionable type) {
        return insert(what, amount, type);
    }

    /** Every waitingFor insert, extract and clear reaches postChange through the list listener. */
    @Inject(method = "postChange", at = @At("TAIL"), require = 1)
    private void aco$rowChanged(AEKey what, CallbackInfo ci) {
        aco$waiting.onChange(what, Jobs.waiting(job));
    }

    /**
     * As AE2's {@code postChange} marks the logic modified whenever its job's awaited items change, so that the crafting
     * service recounts what is being crafted (level emitters in crafting mode) in that tick: a change of what the CPU's
     * v3 jobs await marks it modified when the service reads it ({@link OrderWaits}).
     */
    @Inject(method = "getLastModifiedOnTick", at = @At("HEAD"), require = 1)
    private void aco$v3WaitsChanged(CallbackInfoReturnable<Long> cir) {
        if (OrderWaits.changed((FrontLogic) (Object) this)) {
            lastModifiedOnTick = TickHandler.instance().getCurrentTick();
        }
    }

    /** What a finished or cancelled v3 job could not store stays in the CPU, as AE2's {@code storeItems} leaves it. */
    @Override
    public void aco$keepUnstored(AEKey key, long amount) {
        inventory.insert(key, amount, Actionable.MODULATE);
        cluster.markDirty();
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"), require = 1)
    private void aco$submitted(CallbackInfoReturnable<?> cir) {
        aco$resync();
    }

    @Inject(method = {"readFromNBT", "finishJob"}, at = @At("RETURN"), require = 2)
    private void aco$replaced(CallbackInfo ci) {
        aco$resync();
    }

    @Unique
    private void aco$resync() {
        aco$waiting.resync(Jobs.waiting(job));
        GridWaiting.bumpEpoch();
    }
}
