package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.TaskProgressAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Access to a task of an AE2 job: the executions it still has to push. */
@Mixin(targets = "appeng.crafting.execution.ExecutingCraftingJob$TaskProgress", remap = false)
public interface TaskProgressAccessor extends TaskProgressAccess {
    @Override
    @Accessor("value")
    long aco$value();

    @Override
    @Accessor("value")
    void aco$value(long executions);
}
