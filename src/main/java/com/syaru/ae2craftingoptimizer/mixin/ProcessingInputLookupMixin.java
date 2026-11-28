package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class ProcessingInputLookupMixin implements CraftingExecutionTemplates.ExactProcessingInputs {
    @Shadow @Final private Reference2ObjectMap<Object, ?> lists;

    @Override
    public UnorderedCraftingCandidates.ExactMatch aco$findExactProcessingInput(AEKey key) {
        if (!(key instanceof AEItemKey)
                && (!(key instanceof AEFluidKey fluid) || fluid.hasTag()) && !VerifiedChemicalKey.matches(key)) return null;
        // Processing input validation is equality against one declared key. Other inputs
        // and other variant stores still need ordinary enumeration.
        var group = lists.get(key.getPrimaryKey());
        if (group == null) return UnorderedCraftingCandidates.ExactMatch.MISSING;
        var records = UnorderedCraftingCandidates.unorderedRecords(group);
        return records instanceof UnorderedCraftingCandidates.Access access
                ? access.aco$findStoredProcessingKey(key) : null;
    }
}
