package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class ReceiptProviderMixin {
    @Shadow private boolean adapterAcceptsAll(PatternProviderTarget target, KeyCounter[] inputs) {
        throw new AssertionError();
    }

    @Unique private boolean aco$receiveOffer(PatternProviderTarget target, KeyCounter[] inputs,
            IPatternDetails pattern, IPatternDetails.PatternInputSink sink) {
        var outcome = MekanismPatternReceipt.offer(target, inputs, pattern, sink);
        if (outcome != MekanismPatternReceipt.Outcome.DECLINED_PATH) {
            return outcome == MekanismPatternReceipt.Outcome.COMMITTED;
        }
        if (!adapterAcceptsAll(target, inputs)) return false;
        pattern.pushInputsToExternalInventory(inputs, sink);
        return true;
    }
}
