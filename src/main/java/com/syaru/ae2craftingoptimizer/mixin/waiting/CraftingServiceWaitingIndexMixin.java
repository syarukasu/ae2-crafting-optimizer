package com.syaru.ae2craftingoptimizer.mixin.waiting;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.WaitingIndexOwner;
import com.syaru.ae2craftingoptimizer.optimization.waiting.CraftingWaitingIndex;
import java.util.Set;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch 3: {@code insertIntoCpus} returns 0 at HEAD when no CPU of the grid waits for the key.
 *
 * <p>Priority 10000 places these handlers after every other mixin on the class, so the plugin's
 * post-apply audit sees all foreign insert participants before it proves the gate.</p>
 */
@Mixin(value = CraftingService.class, remap = false, priority = 10000)
public abstract class CraftingServiceWaitingIndexMixin implements WaitingIndexOwner {
    @Shadow
    @Final
    private Set<CraftingCPUCluster> craftingCPUClusters;

    @Unique
    private final CraftingWaitingIndex aco$waiting = new CraftingWaitingIndex((CraftingService) (Object) this);

    @Override
    public CraftingWaitingIndex aco$waitingIndex() {
        return aco$waiting;
    }

    /** Rebuilds the counts from the live CPUs (CPU init, NBT load, job end and grid rebuild). */
    @Unique
    public void aco$rebuildWaitingIndex() {
        aco$waiting.rebuild(craftingCPUClusters);
    }

    @Inject(method = "insertIntoCpus", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$waitingGate(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        if (aco$waiting.isDirty()) {
            aco$rebuildWaitingIndex();
        }
        if (aco$waiting.skips(what, amount)) {
            cir.setReturnValue(0L);
        }
    }

    @Inject(method = "updateCPUClusters", at = @At("HEAD"), require = 1)
    private void aco$waitingClustersChanged(CallbackInfo ci) {
        aco$waiting.markDirty();
    }

    @Inject(method = "submitJob", at = @At("HEAD"), require = 1)
    private void aco$waitingJobSubmitted(CallbackInfoReturnable<?> cir) {
        aco$waiting.markDirty();
    }
}
