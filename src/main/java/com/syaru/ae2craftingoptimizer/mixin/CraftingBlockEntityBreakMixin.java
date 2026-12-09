package com.syaru.ae2craftingoptimizer.mixin;

import appeng.blockentity.crafting.CraftingBlockEntity;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.unified.BreakDrops;
import com.syaru.ae2craftingoptimizer.unified.CpuBlock;
import com.syaru.ae2craftingoptimizer.unified.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.UnifiedJobs;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An AE2 crafting CPU's blocks are broken ({@code breakCluster}: the block is removed, or the cluster is
 * re-formed around it). AE2 cancels its own job and drops the CPU's inventory into the world; the v3 job
 * goes the same way first: held items back to the network, the rest dropped at this block, as AE2 does.
 * A chunk unload does not come here: it reaches {@link #aco$chunkUnloaded}, and only the core block,
 * which saves the CPU, drops the job (no return, no drop; the saved chunk keeps it).
 */
@Mixin(value = CraftingBlockEntity.class, remap = false)
public abstract class CraftingBlockEntityBreakMixin implements CpuBlock {
    @Shadow
    private CraftingCPUCluster cluster;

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
