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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = KeyCounter.class, remap = false)
public class KeyCounterExecutionIndexMixin implements NativeStockCounterAccess {
    @Shadow @Final private Reference2ObjectMap<Object, ?> lists;

    @Inject(method = "getSubIndex", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$reuseNativeExecutionIndex(AEKey key, CallbackInfoReturnable<Object> cir) {
        if ((key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class)
                || !ACOConfig.enableCountedProcessingTransfers()) return;
        // #245/#179: native computeIfAbsent returns this same live index when present.
        Object existing = lists.get(key.getPrimaryKey());
        if (existing != null) cir.setReturnValue(existing);
    }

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
