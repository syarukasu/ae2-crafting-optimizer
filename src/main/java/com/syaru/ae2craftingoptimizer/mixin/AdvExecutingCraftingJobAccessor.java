package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Access to the Advanced AE job's waiting list, task map, remaining output, link, output, owner and tracker. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob", remap = false)
public interface AdvExecutingCraftingJobAccessor extends JobAccess {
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
    net.pedroksl.advanced_ae.common.logic.ElapsedTimeTracker aco$timeTracker();
}
