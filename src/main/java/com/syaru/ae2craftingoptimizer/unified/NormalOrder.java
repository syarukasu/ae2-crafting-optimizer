package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * What a normal order's future ({@link NormalPlanFuture}) does on the server thread once ACO's planner planned: check
 * that the network gives the requester what the plan takes from it, plan again on the amounts it gives, and build the
 * plan as AE2's. AE2's own calculation is never made for it.
 */
interface NormalOrder {
    /** The plan as AE2's plan of the order ({@link VmPlans}). */
    ICraftingPlan build(BigPlan plan);

    /**
     * The keys of the plan's used amounts the network would not give the requester now, each with what it would give
     * ({@code SIMULATE}); empty when it gives every one ({@link UsedStockCheck}).
     */
    Object2LongMap<AEKey> shortfalls(BigPlan plan);

    /** The order planned again from a fresh snapshot, no key counted above its amount in {@code caps}. */
    CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps);

    /** Where {@link #build} and {@link #shortfalls} run: the server thread. */
    Executor server();
}
