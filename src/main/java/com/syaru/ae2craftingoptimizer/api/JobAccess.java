package com.syaru.ae2craftingoptimizer.api;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Map;

/** Read access to an executing job of AE2 or Advanced AE. */
public interface JobAccess {
    ListCraftingInventory aco$waitingFor();

    Map<IPatternDetails, ?> aco$tasks();
}
