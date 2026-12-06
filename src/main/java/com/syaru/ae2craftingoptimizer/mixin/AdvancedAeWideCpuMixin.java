package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingLogicAccess;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExecutionOwner;
import com.syaru.ae2craftingoptimizer.access.PhysicalCraftingCpuOwner;
import java.util.UUID;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU", remap = false)
public abstract class AdvancedAeWideCpuMixin implements PhysicalCraftingCpuOwner {
    @Shadow @Final private AdvCraftingCPUCluster cluster;
    @Shadow @Final UUID uniqueId;
    @Shadow @Final public AdvCraftingCPULogic craftingLogic;

    @Override public Level aco$getPhysicalLevel() { return cluster.getLevel(); }
    @Override public IGrid aco$getPhysicalGrid() { return cluster.getGrid(); }
    @Override public IActionSource aco$getPhysicalSource() { return cluster.getSrc(); }
    @Override public boolean aco$isPhysicalOwnerDestroyed() { return cluster.isDestroyed(); }
    @Override public boolean aco$isPhysicalOwnerActive() { return cluster.isActive(); }
    @Override public String aco$getPhysicalOwnerKey() { return cluster.getBoundsMin().asLong() + ":" + uniqueId; }
    @Override public Object aco$getPhysicalJob() {
        return ((NativeCraftingExecutionOwner) (Object) craftingLogic).aco$getExecutingJob();
    }
    @Override public void aco$updatePhysicalOutput(GenericStack output) { cpu().updateOutput(output); }
    @Override public void aco$markPhysicalOwnerDirty() { cluster.markDirty(); }
    @Override public void aco$finishPhysicalJob(boolean successful) {
        ((ExactCraftingLogicAccess) (Object) craftingLogic).aco$finishExactJob(successful);
        cpu().updateOutput(null);
        cpu().deactivate();
    }

    @org.spongepowered.asm.mixin.Unique
    private AdvCraftingCPU cpu() { return (AdvCraftingCPU) (Object) this; }
}
