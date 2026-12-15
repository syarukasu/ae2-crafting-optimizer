package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only view of the primary buckets for grid fills and streaming a whole mount listing. */
@Mixin(value = KeyCounter.class, remap = false)
public interface KeyCounterAccessor {
    @Accessor("lists")
    Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> aco$lists();
}
