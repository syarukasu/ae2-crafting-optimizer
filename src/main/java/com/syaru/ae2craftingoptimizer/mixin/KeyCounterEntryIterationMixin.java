package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class KeyCounterEntryIterationMixin implements KeyCounterEntryIterator.SmallCounterAccess {
    // AE2's package-private VariantCounter implements Iterable<Entry<AEKey>>.
    @Shadow @Final private Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> lists;

    @Override
    public Iterator<Object2LongMap.Entry<AEKey>> aco$iterateSmallEntryGroups() {
        return KeyCounterEntryIterator.trySmallGroups(lists);
    }
}
