package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class NativeKeyCounterStockMixin implements NativeStockCounterAccess {
    @Shadow @Final private Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> lists;

    @Override public Iterator<Object2LongMap.Entry<AEKey>> aco$iterateStoredEntries() {
        return new KeyCounterEntryIterator(lists.values().iterator());
    }

    @Override public boolean aco$tryAddPositiveStoredAmount(AEKey key, long amount) {
        if (!ACOConfig.enableCountedProcessingTransfers()) return false;
        return aco$tryMergePositiveStoredAmount(key, amount, false);
    }

    @Override public boolean aco$tryProjectPositiveStoredAmount(AEKey key, long amount) {
        return aco$tryMergePositiveStoredAmount(key, amount, true);
    }

    private boolean aco$tryMergePositiveStoredAmount(AEKey key, long amount, boolean saturateNegative) {
        if (key == null || (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class)
                || amount <= 0L) return false;
        Object group = lists.get(key.getPrimaryKey());
        if (group == null) {
            // A missing primary group has no prior quantity. AE2 still chooses and creates its index.
            if (saturateNegative) ((KeyCounter) (Object) this).set(key, amount);
            else ((KeyCounter) (Object) this).add(key, amount);
            return true;
        }
        if (!(group instanceof NativeStockCounterAccess.Variant variant)) return false;
        String name = group.getClass().getName();
        if (!name.equals("appeng.api.stacks.VariantCounter$UnorderedVariantMap")
                && !name.equals("appeng.api.stacks.VariantCounter$FuzzyVariantMap")) return false;
        if (saturateNegative) return variant.aco$tryProjectPositiveStoredAmount(key, amount);
        variant.aco$addPositiveStoredAmount(key, amount);
        return true;
    }
}
