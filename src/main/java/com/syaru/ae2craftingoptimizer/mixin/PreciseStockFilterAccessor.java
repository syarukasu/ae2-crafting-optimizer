package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.access.PreciseStockFilterAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = PrecisePriorityList.class, remap = false)
public abstract class PreciseStockFilterAccessor implements PreciseStockFilterAccess {
    @Shadow @Final private KeyCounter list;

    @Override
    public KeyCounter aco$getFilterCounter() {
        return list;
    }
}
