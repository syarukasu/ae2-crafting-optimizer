package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.access.CraftingTaskProgressAccess;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobLedger;
import java.math.BigInteger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob$TaskProgress", remap = false)
public abstract class AdvancedAeTaskProgressAccessor implements CraftingTaskProgressAccess {
    @Shadow long value;
    @Unique private BigInteger aco$ordinaryRemaining;
    @Unique private long aco$lastNativeRemaining;

    @Override public long aco$getTaskProgress() { return value; }

    @Override public void aco$setTaskProgress(long remaining) {
        value = remaining;
        aco$ordinaryRemaining = null;
    }

    @Override public BigInteger aco$getExactTaskProgress() {
        // The native tail and other existing owners may decrement this field directly.
        if (aco$ordinaryRemaining == null || aco$lastNativeRemaining != value) {
            if (aco$ordinaryRemaining != null && aco$ordinaryRemaining.bitLength() > 63) {
                throw new IllegalStateException("A native AdvancedAE writer changed the projection of a wide task");
            }
            aco$lastNativeRemaining = value;
            aco$ordinaryRemaining = BigInteger.valueOf(value);
        }
        return aco$ordinaryRemaining;
    }

    @Override public void aco$setExactTaskProgress(BigInteger remaining) {
        // The physical job's exact sidecar owns wide counts across saves.
        value = ExactCraftingJobLedger.saturatedLong(remaining);
        aco$lastNativeRemaining = value;
        aco$ordinaryRemaining = remaining;
    }
}
