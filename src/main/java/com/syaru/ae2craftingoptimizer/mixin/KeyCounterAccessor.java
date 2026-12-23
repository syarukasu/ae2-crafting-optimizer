package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.KeyCounterLists;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The rows of a {@code KeyCounter} ({@link KeyCounterLists}). */
@Mixin(value = KeyCounter.class, remap = false)
public interface KeyCounterAccessor extends KeyCounterLists {
    @Override
    @Accessor("lists")
    Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> aco$lists();
}
