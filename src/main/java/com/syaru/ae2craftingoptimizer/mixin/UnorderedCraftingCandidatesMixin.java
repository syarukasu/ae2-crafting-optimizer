package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** The AE2-owned subclass of the pinned fastutil map. */
@Mixin(targets = "appeng.api.stacks.AEKey2LongMap$OpenHashMap", remap = false)
public abstract class UnorderedCraftingCandidatesMixin extends Object2LongOpenHashMap<AEKey>
        implements UnorderedCraftingCandidates.Access, NativeStockCounterAccess.Records {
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

    @Override
    public UnorderedCraftingCandidates.ExactMatch aco$findStoredProcessingKey(AEKey template) {
        if (containsNullKey || !NativeStockCounterAccess.hasPinnedOpenHashTable()) return null;
        if (size == 0) return UnorderedCraftingCandidates.ExactMatch.MISSING;
        // Use the live probe chain so equal keys retain the representative held by the inventory.
        Object[] table = key;
        int slot = HashCommon.mix(template.hashCode()) & mask;
        Object stored;
        while ((stored = table[slot]) != null) {
            if (template.equals(stored)) {
                return new UnorderedCraftingCandidates.ExactMatch((AEKey) stored);
            }
            slot = (slot + 1) & mask;
        }
        return UnorderedCraftingCandidates.ExactMatch.MISSING;
    }

    @Override
    public boolean aco$mergePositiveStoredAmount(AEKey incoming, long amount, boolean saturateNegative) {
        if (incoming == null || amount <= 0L || defRetValue != 0L || !NativeStockCounterAccess.hasPinnedOpenHashTable()) {
            return false;
        }
        Class<?> nativeType = incoming.getClass();
        if (nativeType != AEItemKey.class && nativeType != AEFluidKey.class) return false;
        // The pinned open hash map uses the same key direction, probe order and insertion slot.
        // addTo reverses equals, so leave foreign occupants and their callbacks to the original methods.
        Object[] table = key;
        int slot = HashCommon.mix(incoming.hashCode()) & mask;
        Object stored;
        while ((stored = table[slot]) != null) {
            if (stored.getClass() != nativeType) return false;
            if (incoming.equals(stored)) {
                value[slot] = NativeStockCounterAccess.mergePositive(value[slot], amount, saturateNegative);
                return true;
            }
            slot = (slot + 1) & mask;
        }
        table[slot] = incoming;
        value[slot] = amount;
        if (size++ >= maxFill) rehash(HashCommon.arraySize(size + 1, f));
        return true;
    }
}
