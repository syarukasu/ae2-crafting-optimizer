package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read access to the Advanced AE job's waiting list and task map. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob", remap = false)
public interface AdvExecutingCraftingJobAccessor extends JobAccess {
    @Override
    @Accessor("waitingFor")
    ListCraftingInventory aco$waitingFor();

    @Override
    @Accessor("tasks")
    Map<IPatternDetails, ?> aco$tasks();
}
