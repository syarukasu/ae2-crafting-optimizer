package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import java.util.concurrent.Executor;

/**
 * What a normal order's future ({@link NormalPlanFuture}) does on the server thread once the DAG VM planned: build the
 * VM's plan as AE2's, or make AE2's own calculation of the order, only then, for the orders the VM does not stand for.
 */
interface NormalOrder {
    /** The VM's plan as AE2's plan of the order ({@link VmPlans}). */
    ICraftingPlan build(BigPlan plan);

    /** AE2's own calculation of the order, made now as {@code beginCraftingCalculation} makes it (not run). */
    CraftingCalculation ae2();

    /** Where {@link #build} and {@link #ae2} run: the server thread. */
    Executor server();
}
