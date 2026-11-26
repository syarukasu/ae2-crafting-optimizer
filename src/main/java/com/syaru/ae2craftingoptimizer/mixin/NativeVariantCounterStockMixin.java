package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "appeng.api.stacks.VariantCounter", remap = false)
public abstract class NativeVariantCounterStockMixin implements NativeStockCounterAccess.Variant {
    @Shadow public abstract long get(AEKey key);
    @Shadow public abstract void add(AEKey key, long amount);
    @Shadow public abstract void set(AEKey key, long amount);

    @Override public void aco$addPositiveStoredAmount(AEKey key, long amount) {
        if (aco$tryMergeNativeTable(key, amount, false)) return;
        long previous = get(key);
        if (previous == Long.MAX_VALUE) return;
        long combined = previous + amount;
        if (combined < 0 || combined < previous) {
            set(key, Long.MAX_VALUE);
        } else {
            add(key, amount);
        }
    }

    @Override public boolean aco$tryProjectPositiveStoredAmount(AEKey key, long amount) {
        return aco$tryMergeNativeTable(key, amount, true);
    }

    private boolean aco$tryMergeNativeTable(AEKey key, long amount, boolean saturateNegative) {
        return UnorderedCraftingCandidates.unorderedRecords(this) instanceof NativeStockCounterAccess.Records records
                && records.aco$mergePositiveStoredAmount(key, amount, saturateNegative);
    }
}
