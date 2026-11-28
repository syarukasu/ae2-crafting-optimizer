package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.pattern.AEProcessingPattern;
import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.optimization.CountedNativeContracts;
import com.syaru.ae2craftingoptimizer.optimization.ProcessingExecutionProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = AEProcessingPattern.class, remap = false)
public abstract class NativeProcessingPatternCountedMemoMixin
        implements CountedNativeContracts.NativeRecipeMemoAccess, ProcessingExecutionProgram.Owner {
    @Unique private volatile CountedNativeContracts.RecipeMemo aco$countedRecipeMemo;
    @Unique private volatile ProcessingExecutionProgram aco$processingProgram;
    @Unique private volatile boolean aco$programCompiled;

    @Override public ProcessingExecutionProgram aco$processingProgram(IPatternDetails.IInput[] inputs) {
        if (!aco$programCompiled) {
            aco$processingProgram = ProcessingExecutionProgram.compile(inputs);
            aco$programCompiled = true;
        }
        return aco$processingProgram;
    }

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
