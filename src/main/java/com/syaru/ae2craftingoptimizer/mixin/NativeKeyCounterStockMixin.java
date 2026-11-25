package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class NativeKeyCounterStockMixin implements NativeStockCounterAccess {
    @Shadow @Final private Reference2ObjectMap<Object, ?> lists;

    @Override public boolean aco$tryAddPositiveStoredAmount(AEKey key, long amount) {
        if (key == null || (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class)
                || !ACOConfig.enableCountedProcessingTransfers()) return false;
        Object group = lists.get(key.getPrimaryKey());
        if (!(group instanceof NativeStockCounterAccess.Variant variant)) return false;
        String name = group.getClass().getName();
        if (!name.equals("appeng.api.stacks.VariantCounter$UnorderedVariantMap")
                && !name.equals("appeng.api.stacks.VariantCounter$FuzzyVariantMap")) return false;
        variant.aco$addPositiveStoredAmount(key, amount);
        return true;
    }
}
