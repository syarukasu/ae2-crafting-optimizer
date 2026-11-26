package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** The AE2-owned subclass of the pinned fastutil map. */
@Mixin(targets = "appeng.api.stacks.AEKey2LongMap$OpenHashMap", remap = false)
public abstract class UnorderedCraftingCandidatesMixin extends Object2LongOpenHashMap<AEKey>
        implements UnorderedCraftingCandidates.Access {
    @Unique private UnorderedCraftingCandidates aco$craftingCandidates;

    @Override
    public List<AEKey> aco$unorderedCraftingKeys() {
        if (containsNullKey) {
            aco$craftingCandidates = null;
            return null;
        }
        int count = size;
        var observed = UnorderedCraftingCandidates.observe(aco$craftingCandidates, key, count);
        aco$craftingCandidates = observed;
        return count == 0 ? List.of() : observed;
    }
}
