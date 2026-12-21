package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/** Fixture access to a normal order's future ({@link NormalPlanFuture}). */
public final class PlanFutureProbe {
    private PlanFutureProbe() {
    }

    /** The most AE2 runs of normal orders at once. */
    public static int maxRuns() {
        return NormalPlanFuture.MAX_RUNS;
    }

    /** An order whose VM plan is never built and whose AE2 calculation is {@code job}. */
    public static Future<ICraftingPlan> start(CraftingCalculation job, CompletableFuture<BigPlan> planning) {
        return start(plan -> null, job, planning, new AtomicInteger());
    }

    /**
     * An order whose VM plan {@code build} makes and whose AE2 calculation is {@code job}; {@code made} counts the AE2
     * calculations made. Runs on the calling thread, as on the server thread.
     */
    public static Future<ICraftingPlan> start(Function<BigPlan, ICraftingPlan> build, CraftingCalculation job,
            CompletableFuture<BigPlan> planning, AtomicInteger made) {
        return NormalPlanFuture.start(new NormalOrder() {
            @Override
            public ICraftingPlan build(BigPlan plan) {
                return build.apply(plan);
            }

            @Override
            public CraftingCalculation ae2() {
                made.incrementAndGet();
                return job;
            }

            @Override
            public Executor server() {
                return Runnable::run;
            }
        }, planning);
    }
}
