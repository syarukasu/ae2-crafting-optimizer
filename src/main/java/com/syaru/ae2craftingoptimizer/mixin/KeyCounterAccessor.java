package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Only ACO's private matrix scratch counters can reattach empty buckets. Borrowed inventories are read-only. */
@Mixin(value = KeyCounter.class, remap = false)
public interface KeyCounterAccessor {
    @Accessor("lists")
    Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> aco$lists();
}
