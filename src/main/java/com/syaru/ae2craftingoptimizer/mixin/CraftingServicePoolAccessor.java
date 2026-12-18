package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.service.CraftingService;
import java.util.concurrent.ExecutorService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** AE2's own pool of crafting calculation threads. */
@Mixin(value = CraftingService.class, remap = false)
public interface CraftingServicePoolAccessor {
    @Accessor("CRAFTING_POOL")
    static ExecutorService aco$pool() {
        throw new AssertionError();
    }
}
