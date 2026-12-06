package com.syaru.ae2craftingoptimizer.mixin;

import mekanism.common.recipe.lookup.cache.type.ItemInputCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(value = ItemInputCache.class, remap = false)
public abstract class OrderedRecipeIndexOwnerMarker {
}
