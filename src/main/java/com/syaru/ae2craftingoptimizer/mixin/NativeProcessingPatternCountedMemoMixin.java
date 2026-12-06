package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.pattern.AEProcessingPattern;
import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.optimization.CountedNativeContracts;
import com.syaru.ae2craftingoptimizer.optimization.ProcessingExecutionProgram;
import com.syaru.ae2craftingoptimizer.optimization.OrderedProcessingSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = AEProcessingPattern.class, remap = false)
public abstract class NativeProcessingPatternCountedMemoMixin
        implements CountedNativeContracts.NativeRecipeMemoAccess, ProcessingExecutionProgram.Owner, OrderedProcessingSlots.Owner {
    @Unique private volatile CountedNativeContracts.RecipeMemo aco$countedRecipeMemo;
    @Unique private volatile ProcessingExecutionProgram aco$processingProgram;
    @Unique private volatile boolean aco$programCompiled;
    @Unique private OrderedProcessingSlots aco$nativeInputSlots;

    @Override public OrderedProcessingSlots aco$nativeInputSlots(IPatternDetails.IInput[] live) {
        var slots = aco$nativeInputSlots;
        if (slots == null || !slots.covers(live)) aco$nativeInputSlots = slots = new OrderedProcessingSlots(live);
        return slots;
    }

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
