package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.unified.BreakDrops;
import com.syaru.ae2craftingoptimizer.unified.CpuBlock;
import com.syaru.ae2craftingoptimizer.unified.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.UnifiedJobs;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An Advanced AE (and AQE) quantum computer's blocks are broken ({@code breakCluster}): as AE2 and
 * Advanced AE do for their own jobs, the v3 job is cancelled, held items return to the network and the
 * rest drops into the world at this block. A chunk unload does not come here: it reaches
 * {@link #aco$chunkUnloaded}, and only the core block, which saves the CPU, drops the job (no return,
 * no drop; the saved chunk keeps it).
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.entities.AdvCraftingBlockEntity", remap = false)
public abstract class AdvCraftingBlockEntityBreakMixin implements CpuBlock {
    @Shadow
    private AdvCraftingCPUCluster cluster;

    @Shadow
    public abstract boolean isCoreBlock();

    @Override
    public void aco$chunkUnloaded() {
        UnifiedJobs.onChunkUnloaded(cluster, isCoreBlock());
    }

    @Inject(method = "breakCluster", at = @At("HEAD"), require = 1)
    private void aco$breakUnifiedJob(CallbackInfo ci) {
        if ((Object) cluster instanceof UnifiedHost host) {
            BlockEntity self = (BlockEntity) (Object) this;
            UnifiedJobs.onClusterBroken(host, BreakDrops.at(self.getLevel(), self.getBlockPos()));
        }
    }
}
