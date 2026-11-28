package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageEnchantmentIds;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class NativeKeyCounterStockMixin implements NativeStockCounterAccess, FilteredStockMerge.Counter {
    @Unique private static final boolean aco$mergeChemistry =
            Boolean.getBoolean("aco.measure.nativeChemicalStockMerge");
    @Shadow @Final private Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> lists;

    @Override public Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> aco$storageGroups() {
        return lists;
    }

    @Override public Iterator<Object2LongMap.Entry<AEKey>> aco$iterateStoredEntries() {
        if (!ACOConfig.enableKeyCounterEntryIteration()) return null;
        return new KeyCounterEntryIterator(lists.values().iterator());
    }

    @Override public boolean aco$tryAddPositiveStoredAmount(AEKey key, long amount) {
        if (!ACOConfig.enableCountedProcessingTransfers()) return false;
        return aco$tryMergePositiveStoredAmount(key, amount, false);
    }

    @Override public boolean aco$tryProjectPositiveStoredAmount(AEKey key, long amount) {
        // The active execution index already reuses an existing native group without a fuzzy-size callback.
        if (!ACOConfig.enableCountedProcessingTransfers()) return false;
        return aco$tryMergePositiveStoredAmount(key, amount, true);
    }

    private boolean aco$tryMergePositiveStoredAmount(AEKey key, long amount, boolean saturateNegative) {
        if (key == null || amount <= 0L) return false;
        boolean nativeKey = key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class;
        if (!nativeKey && (saturateNegative || !aco$mergeChemistry || !VerifiedChemicalKey.matches(key))) {
            return false;
        }
        Object group = lists.get(key.getPrimaryKey());
        if (nativeKey && group == null && StorageEnchantmentIds.ENABLED && !saturateNegative
                && (Object) getClass() == KeyCounter.class) {
            // The native lookup already proved zero. Native add still runs durability callbacks and
            // resolves the group again after any callback, including a reentrant insertion.
            ((KeyCounter) (Object) this).add(key, amount);
            return true;
        }
        if (!(group instanceof NativeStockCounterAccess.Variant variant)) return false;
        String name = group.getClass().getName();
        if (!nativeKey && !name.equals("appeng.api.stacks.VariantCounter$UnorderedVariantMap")) return false;
        if (!name.equals("appeng.api.stacks.VariantCounter$UnorderedVariantMap")
                && !name.equals("appeng.api.stacks.VariantCounter$FuzzyVariantMap")) return false;
        if (saturateNegative) return variant.aco$tryProjectPositiveStoredAmount(key, amount);
        variant.aco$addPositiveStoredAmount(key, amount);
        return true;
    }
}
