package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import com.syaru.ae2craftingoptimizer.optimization.OrderedProcessingSlots;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class ProcessingInputLookupMixin implements CraftingExecutionTemplates.ExactProcessingInputs, OrderedProcessingSlots.Lookup {
    @Shadow @Final private Reference2ObjectMap<Object, ?> lists;
    @Unique private int aco$itemPosition = -1;

    @Override public int aco$itemPosition() { return aco$itemPosition; }
    @Override public void aco$setItemPosition(int position) { aco$itemPosition = position; }
    @Override public Object aco$currentFixedItemRecords(AEItemKey key) {
        if (lists.getClass() != Reference2ObjectOpenHashMap.class) return null;
        Object group = lists.get(key.getPrimaryKey());
        return group == null ? OrderedProcessingSlots.EXHAUSTED : UnorderedCraftingCandidates.unorderedRecords(group);
    }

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
