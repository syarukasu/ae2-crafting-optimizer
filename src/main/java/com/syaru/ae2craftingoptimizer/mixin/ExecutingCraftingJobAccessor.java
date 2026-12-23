package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Access to the AE2 job's waiting list, task map, remaining output, link, output, owner and tracker. */
@Mixin(value = ExecutingCraftingJob.class, remap = false)
public interface ExecutingCraftingJobAccessor extends JobAccess {
    @Override
    @Accessor("waitingFor")
    ListCraftingInventory aco$waitingFor();

    @Override
    @Accessor("tasks")
    Map<IPatternDetails, ?> aco$tasks();

    @Override
    @Mutable
    @Accessor("tasks")
    void aco$tasks(Map<IPatternDetails, ?> tasks);

    @Override
    @Accessor("remainingAmount")
    long aco$remainingAmount();

    @Override
    @Accessor("remainingAmount")
    void aco$remainingAmount(long amount);

    @Override
    @Accessor("link")
    CraftingLink aco$link();

    @Override
    @Accessor("finalOutput")
    GenericStack aco$finalOutput();

    @Override
    @Accessor("playerId")
    Integer aco$playerId();

    /** The job's elapsed-time tracker. */
    @Accessor("timeTracker")
    appeng.crafting.execution.ElapsedTimeTracker aco$timeTracker();
}
