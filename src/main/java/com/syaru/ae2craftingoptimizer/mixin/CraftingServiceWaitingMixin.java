package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.crafting.CraftingCalculation;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.hooks.ticking.TickHandler;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import appeng.me.service.helpers.NetworkCraftingProviders;
import com.syaru.ae2craftingoptimizer.api.GridWaitingHost;
import com.syaru.ae2craftingoptimizer.api.ProviderGeneration;
import com.syaru.ae2craftingoptimizer.runtime.GridWaiting;
import com.syaru.ae2craftingoptimizer.runtime.NestedSkip;
import com.syaru.ae2craftingoptimizer.unified.GridCatalog;
import com.syaru.ae2craftingoptimizer.unified.NormalPlanning;
import com.syaru.ae2craftingoptimizer.unified.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.util.Set;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

/**
 * M2 and the v3 jobs of the grid at {@code insertIntoCpus}. First the grid's v3 runtime takes what its
 * jobs await (one bit test when none does); the rest goes on to AE2's CPUs. Then, as before, the call
 * returns 0 at HEAD when no CPU of the grid can take the key, and while every CPU that can take it is
 * tracked, the gate delivers it to those CPUs itself and returns what they took, so the method body (in
 * Advanced AE's and add-ons' versions, which rebuild their CPU lists per call) does not run. Priority 1100
 * applies after Advanced AE's overwrite of the method, so both cover its CPUs.
 *
 * <p>At the end of the service's tick ({@code onServerEndTick} TAIL, after AE2's and Advanced AE's CPU
 * logics ticked) the CPUs of the grid whose v3 jobs did not run yet in this tick catch up: a quantum
 * computer with no sub-CPU job of its own, a CPU no logic tick reached ({@link UnifiedTicker#catchUp}).</p>
 */
@Mixin(value = CraftingService.class, remap = false, priority = 1100)
public abstract class CraftingServiceWaitingMixin implements GridWaitingHost, RuntimeHost, GridWaiting.CpuCensus {
    @Unique
    private final GridWaiting aco$waiting = new GridWaiting(this, this);

    @Shadow
    @Final
    private NetworkCraftingProviders craftingProviders;

    @Shadow
    @Final
    private Set<CraftingCPUCluster> craftingCPUClusters;

    @Shadow
    @Final
    private IGrid grid;

    @Unique
    private GridRuntime<AEKey> aco$runtime;

    @Unique
    private final NestedSkip aco$restSkip = new NestedSkip();

    @Override
    public GridWaiting aco$gridWaiting() {
        return aco$waiting;
    }

    @Override
    public GridRuntime<AEKey> aco$runtime() {
        if (aco$runtime == null) {
            aco$runtime = GridCatalog.runtime((CraftingService) (Object) this);
        }
        return aco$runtime;
    }

    @Override
    public long aco$providerGeneration() {
        return ((Object) craftingProviders) instanceof ProviderGeneration generation ? generation.aco$generation() : 0L;
    }

    @Inject(method = "insertIntoCpus", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$gate(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        long taken = aco$takeIntoJobs(what, amount, type);
        long routed = taken > 0 ? taken
                : aco$waiting.route(what, amount, type, TickHandler.instance().getCurrentTick());
        if (routed != GridWaiting.METHOD) {
            cir.setReturnValue(routed);
        }
    }

    @Override
    public Iterable<ICraftingCPU> aco$cpus() {
        return ((CraftingService) (Object) this).getCpus();
    }

    /** While an inactive or destroyed AE2 cluster holds a job, the gate neither skips nor delivers itself. */
    @Override
    public int aco$hiddenJobs() {
        return GridWaiting.hiddenJobs(craftingCPUClusters);
    }

    /**
     * What the v3 jobs take plus what AE2's CPUs then take of the rest, or 0 if the jobs take nothing.
     * The call that {@link #aco$rest} makes for the rest skips the jobs, which were just offered it; the
     * skip is spent at that call's head, so a call nested in it (a CPU that inserts again, of this key or
     * another) offers to the jobs as any call does.
     */
    @Unique
    private long aco$takeIntoJobs(AEKey what, long amount, Actionable type) {
        if (aco$restSkip.spend()) {
            return 0;
        }
        long taken = RuntimeHost.take(aco$runtime, what, amount, type);
        return taken <= 0 ? 0 : taken + aco$rest(what, amount - taken, type);
    }

    /** The rest to AE2's CPUs; the skip is cleared afterwards also when the call threw before spending it. */
    @Unique
    private long aco$rest(AEKey what, long rest, Actionable type) {
        if (rest <= 0) {
            return 0;
        }
        aco$restSkip.arm();
        try {
            return ((CraftingService) (Object) this).insertIntoCpus(what, rest, type);
        } finally {
            aco$restSkip.disarm();
        }
    }

    @Inject(method = "insertIntoCpus", at = @At("RETURN"), require = 1)
    private void aco$gateResult(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        aco$waiting.afterInsert(cir.getReturnValue());
    }

    @Inject(method = "onServerEndTick", at = @At("TAIL"), require = 1)
    private void aco$catchUp(CallbackInfo ci) {
        UnifiedTicker.catchUp(grid, TickHandler.instance().getCurrentTick());
    }

    /**
     * AE2's own orders: once AE2 built its calculation (stock snapshot, construction hooks of other mods, and
     * Thunderbolt's engine choice just before, at a lower priority), ACO plans it instead of AE2's calculation
     * whenever it can ({@link NormalPlanning}); otherwise AE2 submits its calculation as always.
     */
    @Inject(method = "beginCraftingCalculation", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/ExecutorService;submit(Ljava/util/concurrent/Callable;)Ljava/util/concurrent/Future;",
            shift = At.Shift.BEFORE), cancellable = true, locals = LocalCapture.CAPTURE_FAILHARD, require = 1)
    private void aco$planOrder(Level level, ICraftingSimulationRequester requester, AEKey what, long amount,
            CalculationStrategy strategy, CallbackInfoReturnable<Future<ICraftingPlan>> cir, CraftingCalculation job) {
        Future<ICraftingPlan> planned = NormalPlanning.begin(grid, level, job, strategy);
        if (planned != null) {
            cir.setReturnValue(planned);
        }
    }

    @Inject(method = "updateCPUClusters", at = @At("HEAD"), require = 1)
    private void aco$clustersChanged(CallbackInfo ci) {
        aco$waiting.markDirty();
    }
}
