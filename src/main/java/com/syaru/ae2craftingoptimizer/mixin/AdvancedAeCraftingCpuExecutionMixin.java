package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExecutionOwner;
import com.syaru.ae2craftingoptimizer.access.CountedProviderListAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingLogicAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingTaskProgressAccess;
import com.syaru.ae2craftingoptimizer.api.batch.CountedProcessingTransfers;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.GtThunderboltBridge;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.AdvancedAeCountedWaves;
import com.syaru.ae2craftingoptimizer.optimization.ProcessingExecutionProgram;
import com.syaru.ae2craftingoptimizer.optimization.SingleCraftingProviderExecution;
import java.math.BigInteger;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AdvancedAE owns scheduling, stock, power, job accounting, and notifications. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false, priority = 900)
public abstract class AdvancedAeCraftingCpuExecutionMixin implements NativeCraftingExecutionOwner {
    @Shadow private ExecutingCraftingJob job;
    @Shadow @Final private ListCraftingInventory inventory;
    @Shadow @Final AdvCraftingCPU cpu;
    @Shadow @Final private Set<Consumer<AEKey>> listeners;
    @Shadow public abstract ICraftingLink getLastLink();
    @Unique private boolean aco$countedDeliveryInProgress;
    @Unique private static MethodHandle aco$aqeExactOwner;
    @Unique private static MethodHandle aco$aqeCountedOwner;
    @Unique private static boolean aco$aqeOwnerResolved;

    @Override
    public Object aco$getExecutingJob() {
        return job;
    }

    @Override
    public ICraftingInventory aco$getCraftingInventory() {
        return inventory;
    }

    @Unique
    private KeyCounter[] aco$refillNextOrdinaryProvider(IPatternDetails pattern, ICraftingInventory source,
            Level level, KeyCounter expected, KeyCounter containers, Iterator<?> remainingProviders) {
        if (GtThunderboltBridge.providerCursorExhausted(remainingProviders)
                && level instanceof ServerLevel server && server.getServer().isSameThread()
                && cpu.getClass() == AdvCraftingCPU.class && source == inventory
                && source.getClass() == ListCraftingInventory.class
                && (!(source instanceof ExactCraftingInventoryAccess exactStock) || !exactStock.aco$hasExactCounts())
                && listeners.getClass() == HashSet.class && listeners.isEmpty()
                && !aco$countedDeliveryInProgress && !SingleCraftingProviderExecution.isOwnedByExactExecution(job)
                && !((Object) this instanceof ExactCraftingLogicAccess exact && exact.aco$hasUnreadExactJob())
                && CraftingMaterialFlowOwnership.closedAdvancedRefill() && aco$ownsOrdinaryAaeWave()
                && ProcessingExecutionProgram.hasFixedInputs(pattern)) {
            // The same cursor immediately drives the native loop. With no remaining provider,
            // the temporary payload would only be taken out of stock and put back.
            InfinityRefreshTrace.count("craft.exhaustedRefillSkipped", 1);
            return null;
        }
        return CraftingCpuHelper.extractPatternInputs(pattern, source, level, expected, containers);
    }

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$dispatchCountedDelivery(int grant, CraftingService service, IEnergyService energy,
            Level level, CallbackInfoReturnable<Integer> cir) {
        if (aco$countedDeliveryInProgress || SingleCraftingProviderExecution.isOwnedByExactExecution(job)
                || (Object) this instanceof ExactCraftingLogicAccess exact && exact.aco$hasUnreadExactJob()) {
            cir.setReturnValue(0);
            return;
        }
        if (grant <= 1 || !OrderedExecutionFeatures.advancedCpuCountedWaves() || !CountedProcessingTransfers.enabled()
                || !(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || cpu.getClass() != AdvCraftingCPU.class
                || !getClass().getName().equals("net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic")
                || listeners.getClass() != HashSet.class || !listeners.isEmpty()
                || !CraftingMaterialFlowOwnership.closedAdvancedOrdinaryWaves() || !aco$ownsOrdinaryAaeWave()
                || !((Object) job instanceof CraftingJobTransactionAccess access)
                || !(access.aco$getWaitingFor() instanceof ListCraftingInventory waiting)) return;

        var tasks = access.aco$getTasks();
        var currentJob = job;
        aco$countedDeliveryInProgress = true;
        try {
            int accepted = AdvancedAeCountedWaves.execute(tasks, grant, service, energy, inventory, waiting,
                    AdvancedAeCountedWaves.jobGuard(this, currentJob, listeners), cpu::markDirty);
            if (accepted >= 0) {
                InfinityRefreshTrace.count("craft.advancedCpuCountedExecutions", accepted);
                cir.setReturnValue(accepted);
                return;
            }
            aco$trySingleReceiver(grant, service, energy, level, tasks, waiting, cir);
        } finally {
            aco$countedDeliveryInProgress = false;
        }
    }

    @Unique
    private boolean aco$ownsOrdinaryAaeWave() {
        if (!CraftingMaterialFlowOwnership.advancedAqePresent()) return true;
        if (!aco$aqeOwnerResolved) {
            aco$aqeOwnerResolved = true;
            try {
                // This method is woven into the same CPU class as AQE's private guard.
                var lookup = MethodHandles.lookup();
                var predicate = MethodType.methodType(boolean.class);
                aco$aqeExactOwner = lookup.findVirtual(lookup.lookupClass(), "aqe$hasPhysicalExecution", predicate);
                aco$aqeCountedOwner = lookup.findVirtual(lookup.lookupClass(), "aqe$countedLongCpu", predicate);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
        if (aco$aqeExactOwner == null || aco$aqeCountedOwner == null) return false;
        try {
            // The signature-polymorphic call must not carry the mixin class in its descriptor.
            return !(boolean) aco$aqeExactOwner.invoke((Object) this) && !(boolean) aco$aqeCountedOwner.invoke((Object) this);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        } catch (Throwable unexpected) {
            if (unexpected instanceof Error error) throw error;
            return false;
        }
    }

    @Unique
    private void aco$trySingleReceiver(int grant, CraftingService service, IEnergyService energy, Level level,
            Map<IPatternDetails, Object> tasks, ListCraftingInventory waiting, CallbackInfoReturnable<Integer> cir) {
        if (tasks.size() != 1) return;
        var task = tasks.entrySet().iterator().next();
        var pattern = task.getKey();
        if (pattern.getClass() != AEProcessingPattern.class
                || !(task.getValue() instanceof CraftingTaskProgressAccess progress)) return;
        var remaining = progress.aco$getExactTaskProgress();
        if (remaining.compareTo(BigInteger.TWO) < 0
                || !(service.getProviders(pattern) instanceof CountedProviderListAccess route)) return;
        var providers = route.aco$copyProviderOrderWithoutRotation();
        if (providers.size() != 1) return;
        var provider = providers.get(0);
        var result = CountedProcessingTransfers.transferOrdinaryWaves(pattern, remaining, grant,
                inventory, waiting, provider, energy, level);
        if (result == null) return;
        if (result.executions() == 0) {
            cir.setReturnValue(0);
            return;
        }
        // Transfer already charged the energy after the real push. No fallback after acceptance.
        for (var output : result.expectedOutputs().entrySet()) {
            waiting.insert(output.getKey(), output.getValue().longValueExact(), Actionable.MODULATE);
        }
        cpu.markDirty();
        var left = remaining.subtract(BigInteger.valueOf(result.executions()));
        progress.aco$setExactTaskProgress(left);
        if (left.signum() == 0) tasks.remove(pattern);
        cir.setReturnValue(result.executions());
    }

    // AQE can own native input extraction, and a higher-priority machine handoff can own the ordinary push.
    @Redirect(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;"
                    + "pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"),
            require = 0)
    private boolean aco$pushOrdinaryPattern(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        try (var trace = ProviderTransferTrace.REQUESTED
                ? ProviderTransferTrace.open(this, getLastLink(), provider, pattern) : null) {
            boolean accepted = SingleCraftingProviderExecution.push(provider, pattern, inputs);
            return trace == null ? accepted : trace.finish(accepted);
        }
    }
}
