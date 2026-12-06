package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.service.CraftingService;
import org.spongepowered.asm.mixin.Mixin;

/** Applies the result-order rewrite after Crazy AE2 Addons has supplied its insert method. */
@Mixin(value = CraftingService.class, remap = false)
public abstract class CrazyCraftingResultCpuOrderMixin {
}
