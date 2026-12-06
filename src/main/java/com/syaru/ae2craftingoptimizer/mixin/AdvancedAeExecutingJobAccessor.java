package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob", remap = false)
public interface AdvancedAeExecutingJobAccessor {
    @Accessor("tasks")
    Map<IPatternDetails, Object> aco$getCountedTasks();

    @Accessor("waitingFor")
    ListCraftingInventory aco$getCountedWaitingFor();
}
