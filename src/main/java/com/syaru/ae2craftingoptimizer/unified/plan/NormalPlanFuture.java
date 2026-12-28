package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The plan of a normal order ({@link NormalOrders}): ACO's plan, built as AE2's ({@link VmPlans}), and nothing else.
 * AE2's own calculation is never made: a plan ACO's planner could not make (stale, beyond a long), a
 * planning that failed and a build that failed all end the order's future exceptionally at once, on the server thread,
 * which AE2's crafting menu shows as an error; the reason is logged ({@link PlanFailures}). Before a plan is built the
 * network is asked, per key the plan takes from it, what it would give the requester ({@link Order#shortfalls});
 * a key it gives less of is capped at that and the order planned again, at most {@link #MAX_REPLANS} times, so that the
 * plan never counts on stock the job could not extract when it starts. A cancelled order is over: its planning is
 * cancelled, and so is a planning again in progress. What an order holds is given up whenever it ends without a plan, and
 * when it is cancelled, though it has one ({@link Order#dropped}).
 */
final class NormalPlanFuture implements Future<ICraftingPlan> {
    /** The most times an order is planned again on capped stock before its last plan is built as it is. */
    static final int MAX_REPLANS = 4;
    private final CompletableFuture<ICraftingPlan> result = new CompletableFuture<>();
    private final Order order;
    /** The caps every planning again reads, merged over the rounds; guarded by this. */
    private final Object2LongOpenHashMap<AEKey> caps = new Object2LongOpenHashMap<>();
    /** The planning in progress, cancelled with the order; guarded by this. */
    private CompletableFuture<BigPlan> planning;
    /** How many times the order was planned again; guarded by this. */
    private int replans;

    private NormalPlanFuture(Order order, CompletableFuture<BigPlan> planning) {
        this.order = order;
        this.planning = planning;
    }

    /** The plan of {@code order}, from {@code planning} and the plannings again it may need. */
    static NormalPlanFuture start(Order order, CompletableFuture<BigPlan> planning) {
        NormalPlanFuture future = new NormalPlanFuture(order, planning);
        future.await(planning);
        return future;
    }

    private void await(CompletableFuture<BigPlan> next) {
        next.whenCompleteAsync(this::planned, order.server());
    }

    /** Server thread: nothing for a cancelled order, an error for a plan that cannot stand, else the plan built. */
    private void planned(BigPlan plan, Throwable error) {
        if (result.isDone()) {
            return;
        }
        if (cancelled(plan, error)) {
            cancel(false);
        } else if (error != null) {
            fail(PlanFailures.planning(error));
        } else if (!PlanFailures.buildable(plan)) {
            fail(PlanFailures.declined(plan));
        } else {
            settle(plan);
        }
    }

    /**
     * Plans the order again where {@code plan} is short, else builds it. The check and the next snapshot ask the network and
     * the patterns of other mods, on the server thread: one that throws ends the order as a first planning that throws does.
     */
    private void settle(BigPlan plan) {
        boolean again;
        try {
            again = replanned(plan);
        } catch (RuntimeException | Error failed) {
            fail(PlanFailures.replanning(plan, failed));
            return;
        }
        if (!again) {
            finish(plan);
        }
    }

    /** The planning ended because the order was cancelled: its run was interrupted or its future cancelled. */
    private static boolean cancelled(BigPlan plan, Throwable error) {
        return plan != null && plan.is(BigPlan.CANCELLED) || error instanceof CancellationException
                || error != null && error.getCause() instanceof CancellationException;
    }

    /** Whether the order is planned again because the network gives less of a key than {@code plan} takes. */
    private synchronized boolean replanned(BigPlan plan) {
        if (replans >= MAX_REPLANS || result.isDone()) {
            return false;
        }
        Object2LongMap<AEKey> shortfall = order.shortfalls(plan);
        if (shortfall.isEmpty()) {
            return false;
        }
        UsedStockCheck.merge(caps, shortfall);
        replans++;
        PlanFailures.replanned(plan, shortfall.size(), replans);
        planning = order.replan(new Object2LongOpenHashMap<>(caps));
        await(planning);
        return true;
    }

    /** The plan built as AE2's; a build that throws, an {@link Error} too, ends the order with the reason logged. */
    private void finish(BigPlan plan) {
        try {
            result.complete(order.build(plan));
        } catch (RuntimeException | Error failed) {
            fail(PlanFailures.build(plan, failed));
        }
    }

    /** The order ends with {@code reason}, also where giving up what it holds throws. */
    private void fail(Throwable reason) {
        try {
            order.dropped();
        } finally {
            result.completeExceptionally(reason);
        }
    }

    @Override
    public synchronized boolean cancel(boolean interrupt) {
        boolean cancelled = result.cancel(interrupt);
        planning.cancel(interrupt);
        order.dropped();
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

    /**
     * What a normal order's future ({@link NormalPlanFuture}) does on the server thread once ACO's planner planned: check
     * that the network gives the requester what the plan takes from it, plan again on the amounts it gives, and build the
     * plan as AE2's. AE2's own calculation is never made for it.
     */
    interface Order {
        /** The plan as AE2's plan of the order ({@link VmPlans}). */
        ICraftingPlan build(BigPlan plan);

        /**
         * The keys of the plan's used amounts the network would not give the requester now, each with what it would give
         * ({@code SIMULATE}); empty when it gives every one ({@link UsedStockCheck}).
         */
        Object2LongMap<AEKey> shortfalls(BigPlan plan);

        /** The order planned again from a fresh snapshot, no key counted above its amount in {@code caps}. */
        CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps);

        /** The order ended without a plan, or was cancelled: it gives up what it holds, if anything. */
        default void dropped() {
            // Most orders hold nothing.
        }

        /** Where {@link #build} and {@link #shortfalls} run: the server thread. */
        Executor server();
    }
}
