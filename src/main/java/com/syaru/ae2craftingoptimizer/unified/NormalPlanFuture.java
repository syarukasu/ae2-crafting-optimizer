package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The plan of a normal order ({@link NormalOrders}): the DAG VM's, built as AE2's ({@link VmPlans}), or, when the VM
 * cannot stand for AE2 (too complex, not long-safe, or the build fails), AE2's own calculation of the order, made then
 * and run as AE2 runs it ({@code CraftingCalculation.run}, paced by the server tick) on threads like AE2's crafting
 * pool, which starts every calculation at once as AE2's does, up to {@link #MAX_RUNS} at once (a run beyond them waits
 * for a thread, and AE2's pace starts only when it runs). A cancelled order is over: neither its VM plan nor AE2's
 * calculation is made, and AE2's run in progress is cancelled as cancelling AE2's own future does (its thread is
 * interrupted).
 */
final class NormalPlanFuture implements Future<ICraftingPlan> {
    /**
     * The most AE2 runs at once: far beyond what the server can pace in a tick (each run AE2 paces takes its share of
     * every tick), so that AE2's own pace bounds them first, while a burst never grows without bound.
     */
    static final int MAX_RUNS = Math.max(32, Runtime.getRuntime().availableProcessors() * 4);
    /** Threads like AE2's crafting pool's (daemons, made as needed, gone after a minute idle), at most {@link #MAX_RUNS}. */
    private static final ExecutorService AE2_RUNS = pool();
    private final CompletableFuture<ICraftingPlan> result = new CompletableFuture<>();
    private final NormalOrder order;
    /** The DAG VM's plan of the order: cancelled with the order, so that its planner run stops ({@link PlannerRuns}). */
    private final CompletableFuture<BigPlan> planning;
    /** AE2's own run of the order, once the VM's plan was not taken; guarded by this. */
    private Future<?> ae2Run;

    private NormalPlanFuture(NormalOrder order, CompletableFuture<BigPlan> planning) {
        this.order = order;
        this.planning = planning;
    }

    private static ExecutorService pool() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(MAX_RUNS, MAX_RUNS, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "ACO AE2 Crafting Calculator");
                    thread.setDaemon(true);
                    return thread;
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    /** The plan of {@code order}, from {@code planning} when it can stand for AE2's. */
    static NormalPlanFuture start(NormalOrder order, CompletableFuture<BigPlan> planning) {
        NormalPlanFuture future = new NormalPlanFuture(order, planning);
        planning.whenCompleteAsync(future::planned, order.server());
        return future;
    }

    /** Server thread: the VM's plan, nothing for a cancelled order, else AE2's own calculation. */
    private void planned(BigPlan plan, Throwable error) {
        if (result.isDone()) {
            return;
        }
        if (cancelled(plan, error)) {
            result.cancel(false);
            return;
        }
        ICraftingPlan built = error == null ? built(plan) : failedPlanning(error);
        if (built != null) {
            result.complete(built);
        } else {
            runAe2();
        }
    }

    /** The planning ended because the order was cancelled: its run was interrupted or its future cancelled. */
    private static boolean cancelled(BigPlan plan, Throwable error) {
        return plan != null && plan.is(BigPlan.CANCELLED) || error instanceof CancellationException
                || error != null && error.getCause() instanceof CancellationException;
    }

    /**
     * The VM's plan as AE2's, or null when the VM does not stand for AE2's calculation of the order (the reason is
     * logged, {@link PlanFallbacks}): a build that throws, an {@link Error} too, is logged as one line, never silently.
     */
    private ICraftingPlan built(BigPlan plan) {
        if (plan == null || !plan.known() || !plan.is(BigPlan.LONG_SAFE)) {
            PlanFallbacks.declined(plan);
            return null;
        }
        try {
            return order.build(plan);
        } catch (RuntimeException | Error failed) {
            PlanFallbacks.failed(plan, failed);
            return null;
        }
    }

    /** The VM's planning failed with {@code error} (not a cancel): logged, and AE2 plans the order. */
    private static ICraftingPlan failedPlanning(Throwable error) {
        PlanFallbacks.planningFailed(error);
        return null;
    }

    /** AE2's own calculation of the order, made now and run; nothing once the order was cancelled. */
    private synchronized void runAe2() {
        if (result.isDone()) {
            return;
        }
        try {
            CraftingCalculation job = order.ae2();
            ae2Run = AE2_RUNS.submit(() -> ae2(job));
        } catch (RuntimeException | Error failed) {
            result.completeExceptionally(failed);
        }
    }

    /**
     * AE2's run; whatever it throws, an {@link Error} too (a {@code StackOverflowError} of the tree's recursion), ends
     * the order's future exceptionally, so that whoever waits on it is not left waiting.
     */
    private void ae2(CraftingCalculation job) {
        try {
            result.complete(job.run());
        } catch (RuntimeException | Error failed) {
            result.completeExceptionally(failed);
        }
    }

    @Override
    public synchronized boolean cancel(boolean interrupt) {
        boolean cancelled = result.cancel(interrupt);
        planning.cancel(interrupt);
        if (ae2Run != null) {
            ae2Run.cancel(interrupt);
        }
        return cancelled;
    }

    @Override
    public boolean isCancelled() {
        return result.isCancelled();
    }

    @Override
    public boolean isDone() {
        return result.isDone();
    }

    @Override
    public ICraftingPlan get() throws InterruptedException, ExecutionException {
        return result.get();
    }

    @Override
    public ICraftingPlan get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException,
            TimeoutException {
        return result.get(timeout, unit);
    }
}
