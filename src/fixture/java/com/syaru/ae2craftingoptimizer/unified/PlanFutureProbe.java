package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** Fixture access to a normal order's future ({@link NormalPlanFuture}). */
public final class PlanFutureProbe {
    private PlanFutureProbe() {
    }

    public static Future<ICraftingPlan> start(CraftingCalculation job, CompletableFuture<BigPlan> planning) {
        return NormalPlanFuture.start(job, planning);
    }
}
