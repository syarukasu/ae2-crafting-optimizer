package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class KeyCounterEntryIterationMixin {
    // AE2's package-private VariantCounter implements Iterable<Entry<AEKey>>.
    @Shadow @Final private Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> lists;

    @Inject(method = "iterator()Ljava/util/Iterator;", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$iterateEntryGroups(CallbackInfoReturnable<Iterator<Object2LongMap.Entry<AEKey>>> cir) {
        if (ACOConfig.enableKeyCounterEntryIteration()) {
            cir.setReturnValue(new KeyCounterEntryIterator(lists.values().iterator()));
        }
    }
}
