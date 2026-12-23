package com.syaru.ae2craftingoptimizer.api;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Map;

/** Access to an executing job of AE2 or Advanced AE. */
public interface JobAccess {
    ListCraftingInventory aco$waitingFor();

    Map<IPatternDetails, ?> aco$tasks();

    /** Replaces the job's task map (with the view of a v3 job's tasks, {@code ShownTasks}). */
    void aco$tasks(Map<IPatternDetails, ?> tasks);

    /** How much of the final output the job still awaits. */
    long aco$remainingAmount();

    void aco$remainingAmount(long amount);

    /** The job's crafting link (its id is the job's). */
    CraftingLink aco$link();

    /** The job's requested output, as the CPU shows it. */
    GenericStack aco$finalOutput();

    /** AE2's player id of the job's owner, or null. */
    Integer aco$playerId();
}
