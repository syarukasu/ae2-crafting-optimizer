package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputReadiness;
import com.syaru.ae2craftingoptimizer.optimization.ServerTickClock;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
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
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvancedAeInputReadinessMixin {
    @Unique private static final long aco$checkpointTick = Long.getLong("aco.measure.executionCheckpointTick", -1L);
    @Shadow @Final AdvCraftingCPU cpu;
    @Shadow private ExecutingCraftingJob job;
    @Shadow @Final private ListCraftingInventory inventory;
    @Shadow @Final private Set<Consumer<AEKey>> listeners;
    @Shadow private void postChange(AEKey key) { throw new AssertionError(); }
    @Shadow public abstract GenericStack getFinalJobOutput();
    @Shadow public abstract void writeToNBT(CompoundTag target);
    @Unique private ExecutingCraftingJob aco$readinessJob;

    @Inject(method = "tickCraftingLogic", at = @At("RETURN"), require = 1)
    private void aco$recordExecutionCheckpoint(IEnergyService energy, CraftingService service, CallbackInfo ci) {
        if (aco$checkpointTick < 0 || ServerTickClock.currentTick() != aco$checkpointTick || job == null) return;
        var output = getFinalJobOutput();
        if (output == null) return;
        var snapshot = new CompoundTag();
        writeToNBT(snapshot);
        var saved = snapshot.getCompound("job");
        var tasks = saved.getList("tasks", 10);
        var remainingCopies = BigInteger.ZERO;
        for (int i = 0; i < tasks.size(); i++) {
            remainingCopies = remainingCopies.add(BigInteger.valueOf(tasks.getCompound(i).getLong("#craftingProgress")));
        }
        AE2CraftingOptimizer.LOGGER.info(
                "ACO execution checkpoint tick={} output={} ordered={} remaining={} patterns={} copies={} waitingRows={}",
                aco$checkpointTick, output.what().getId(), output.amount(), saved.getLong("remainingAmount"),
                tasks.size(), remainingCopies, saved.getList("waitingFor", 10).size());
    }

    @Inject(method = "executeCrafting", at = @At("HEAD"), require = 1)
    private void aco$attachReadiness(int grant, CraftingService service, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        aco$bindReadiness(level);
    }

    @Inject(method = "tickCraftingLogic", at = @At("HEAD"), require = 1)
    private void aco$attachBeforeThunderbolt(IEnergyService energy, CraftingService service, CallbackInfo ci) {
        if (OrderedExecutionFeatures.crafting() || OrderedExecutionFeatures.advancedCpuOrdinaryFirstRequested()) {
            aco$bindReadiness(cpu.getLevel());
        }
    }

    @Unique
    private void aco$bindReadiness(Level level) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || !(inventory instanceof CraftingInputReadiness.Inventory access)) return;
        var current = ACOConfig.nativeExecutionQueriesEnabled() ? job : null;
        if (aco$readinessJob == current) return;
        aco$readinessJob = current;
        access.aco$setReadiness(current != null && inventory.getClass() == ListCraftingInventory.class
                && (Object) inventory.list instanceof KeyCounterPrimaryGroupsAccess stock
                        ? new CraftingInputReadiness(stock, this::aco$unobservedStock, this::postChange) : null);
    }

    @Unique
    private boolean aco$unobservedStock() {
        return OrderedExecutionFeatures.crafting() && listeners.getClass() == HashSet.class && listeners.isEmpty()
                && ((Object) this).getClass().getName().equals("net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic")
                && CraftingMaterialFlowOwnership.closedAdvancedFluidRollback();
    }

    @Inject(method = "postChange", at = @At("HEAD"), require = 1)
    private void aco$invalidateInputReadiness(AEKey key, CallbackInfo ci) {
        if (inventory instanceof CraftingInputReadiness.Inventory access) {
            var readiness = access.aco$readiness();
            if (readiness != null) readiness.changed(key);
        }
    }

    @Inject(method = "finishJob", at = @At("HEAD"), require = 1)
    private void aco$releaseReadiness(boolean cancel, CallbackInfo ci) {
        aco$readinessJob = null;
        if (inventory instanceof CraftingInputReadiness.Inventory access) access.aco$setReadiness(null);
    }
}
