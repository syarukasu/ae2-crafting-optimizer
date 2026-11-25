package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "appeng.api.stacks.VariantCounter", remap = false)
public abstract class NativeVariantCounterStockMixin implements NativeStockCounterAccess.Variant {
    @Shadow public abstract long get(AEKey key);
    @Shadow public abstract void add(AEKey key, long amount);
    @Shadow public abstract void set(AEKey key, long amount);

    @Override public void aco$addPositiveStoredAmount(AEKey key, long amount) {
        long previous = get(key);
        if (previous == Long.MAX_VALUE) return;
        long combined = previous + amount;
        // Match ExtendedAE Plus 1.5.5's overflow and negative-facade handling.
        if (combined < 0 || combined < previous) {
            set(key, Long.MAX_VALUE);
        } else {
            add(key, amount);
        }
    }
}
