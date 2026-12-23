package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.TaskProgressAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Access to a task of an Advanced AE job: the executions it still has to push. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob$TaskProgress", remap = false)
public interface AdvTaskProgressAccessor extends TaskProgressAccess {
    @Override
    @Accessor("value")
    long aco$value();

    @Override
    @Accessor("value")
    void aco$value(long executions);
}
