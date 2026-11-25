package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.optimization.CountedNativeContracts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = AEProcessingPattern.class, remap = false)
public abstract class NativeProcessingPatternCountedMemoMixin implements CountedNativeContracts.NativeRecipeMemoAccess {
    @Unique private volatile CountedNativeContracts.RecipeMemo aco$countedRecipeMemo;

    @Override
    public CountedNativeContracts.RecipeMemo aco$getCountedRecipeMemo() {
        var memo = aco$countedRecipeMemo;
        if (memo == null) {
            // Concurrent cold reads may establish equivalent independent memos. Every offer checks
            // the current declaration before reusing one, and no inventory belongs to this memo.
            memo = new CountedNativeContracts.RecipeMemo();
            aco$countedRecipeMemo = memo;
        }
        return memo;
    }
}
