package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "appeng.api.stacks.VariantCounter", remap = false)
public abstract class NativeVariantCounterStockMixin implements NativeStockCounterAccess.Variant, FilteredStockMerge.Group {
    @Shadow public abstract boolean isDropZeros();
    @Override public FilteredStockMerge.Records aco$plainListingRecords() {
        return !isDropZeros() && UnorderedCraftingCandidates.unorderedRecords(this) instanceof FilteredStockMerge.Records records
                ? records : null;
    }
    @Shadow public abstract long get(AEKey key);
    @Shadow public abstract void add(AEKey key, long amount);
    @Shadow public abstract void set(AEKey key, long amount);

    @Redirect(method = { "addAll", "removeAll", "invert" }, at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectSet;iterator()Lit/unimi/dsi/fastutil/objects/ObjectIterator;"),
            require = 0, allow = 3)
    private ObjectIterator<Object2LongMap.Entry<AEKey>> aco$iterateNativeSource(
            ObjectSet<Object2LongMap.Entry<AEKey>> entries) {
        if ((OrderedExecutionFeatures.crafting() || OrderedExecutionFeatures.storage())
                && entries instanceof Object2LongMap.FastEntrySet<AEKey> nativeEntries
                && entries.getClass().getClassLoader() == Object2LongOpenHashMap.class.getClassLoader()
                && entries.getClass().getName().equals(
                        "it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap$MapEntrySet")
                && NativeStockCounterAccess.hasPinnedOpenHashTable()) {
            // Add/remove take the key and quantity by value; invert only writes the current entry.
            return nativeEntries.fastIterator();
        }
        return entries.iterator();
    }

    @Override public void aco$addPositiveStoredAmount(AEKey key, long amount) {
        if (aco$tryMergeNativeTable(key, amount, false)) return;
        long previous = get(key);
        if (previous == Long.MAX_VALUE) return;
        long combined = previous + amount;
        if (combined < 0 || combined < previous) {
            set(key, Long.MAX_VALUE);
        } else {
            add(key, amount);
        }
    }

    @Override public boolean aco$tryProjectPositiveStoredAmount(AEKey key, long amount) {
        return aco$tryMergeNativeTable(key, amount, true);
    }

    private boolean aco$tryMergeNativeTable(AEKey key, long amount, boolean saturateNegative) {
        return UnorderedCraftingCandidates.unorderedRecords(this) instanceof NativeStockCounterAccess.Records records
                && records.aco$mergePositiveStoredAmount(key, amount, saturateNegative);
    }
}
