package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.google.common.collect.MapMaker;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.runtime.audit.PlanningVetoes;
import com.syaru.ae2craftingoptimizer.unified.returns.HeldStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import org.slf4j.Logger;

/**
 * The start of an order in AE2's confirm menu whose plan took too long to be made again while the server waits ({@link
 * StartPlans}) and now takes more than the network gives. What is left of its items is taken out of the network and held
 * for it ({@link HeldStock}), and the same order is planned again off the server thread, on the held items and the
 * network's together. Every plan that comes back takes what it uses beyond the held items, until one gets all of it: nothing
 * can take from it any more, and it starts with the held items. An order that can no longer be made whole gives everything
 * back, and the menu shows what is missing. Server thread only, but for the planning.
 */
public final class StartHolds {
    private static final Logger LOG = LogUtils.getLogger();
    /** The plans that hold all they take, until they are submitted. */
    private static final ConcurrentMap<ICraftingPlan, HeldStock> HELD = new MapMaker().weakKeys().makeMap();

    private StartHolds() {
    }

    /**
     * The plan the menu is to wait for, then start, in place of {@code plan}, or null where {@code plan} starts now.
     * Cancelling it gives back what is held.
     */
    public static Future<ICraftingPlan> begin(ICraftingPlan plan, IGrid grid, IActionSource source) {
        if (grid == null || source == null || plan.simulation() || !StartPlans.slow(plan) || HELD.containsKey(plan)) {
            return null;
        }
        if (!PlanningTerms.allow(PlanningVetoes.gate(), grid) || !StartPlans.isShort(plan, grid, source)) {
            return null;
        }
        return hold(plan, grid, source);
    }

    private static Future<ICraftingPlan> hold(ICraftingPlan plan, IGrid grid, IActionSource source) {
        IGridNode pivot = grid.getPivot();
        NormalOrders.Request request = new NormalOrders.Request(grid, pivot == null ? null : pivot.getLevel(),
                () -> source, plan.finalOutput());
        Order order = new Order(
                new NormalOrders.Order(request, CalculationStrategy.REPORT_MISSING_ITEMS, System.nanoTime()),
                source, new HeldStock(grid, request.level(), source), new Object2LongOpenHashMap<>());
        try {
            order.takes(plan.usedItems());
            Future<ICraftingPlan> again = NormalPlanFuture.start(order, order.replan(order.caps()));
            LOG.debug("ACO holds the items of {} and plans it again: the network gave less than the plan took",
                    plan.finalOutput());
            StartPlans.tell(source, "aco.order.start_held", plan.finalOutput());
            return again;
        } catch (RuntimeException failed) {
            LOG.warn("ACO could not plan {} again at its start; the plan starts as it was", plan.finalOutput(), failed);
            order.dropped();
            return null;
        }
    }

    /**
     * {@code submit} of {@code plan} with the items held for it in the network, or null where none are. What the submit
     * leaves of them goes back, however it ends.
     */
    public static ICraftingSubmitResult submit(ICraftingPlan plan, IActionSource source,
            Supplier<ICraftingSubmitResult> submit) {
        HeldStock held = HELD.remove(plan);
        if (held == null) {
            return null;
        }
        ICraftingSubmitResult result;
        try (HeldStock.Mount ignored = held.mount()) {
            result = submit.get();
        } finally {
            held.giveBack();
        }
        if (result.successful()) {
            StartPlans.tell(source, "aco.order.start_replanned", plan.finalOutput());
        }
        return result;
    }

    /** The order planned again as {@code order}, on what is {@code held} for it, no key counted above its {@code caps}. */
    private record Order(NormalOrders.Order order, IActionSource source, HeldStock held,
            Object2LongOpenHashMap<AEKey> caps) implements NormalPlanFuture.Order {
        /** Holds what {@code used} takes; whether all of it is held then. A key it gets less of is capped at that. */
        boolean takes(KeyCounter used) {
            boolean all = true;
            for (Object2LongMap.Entry<AEKey> entry : used) {
                all &= takes(entry.getKey(), entry.getLongValue());
            }
            return all;
        }

        private boolean takes(AEKey key, long amount) {
            boolean all = held.take(key, amount);
            if (!all) {
                caps.put(key, held.amount(key));
            }
            return all;
        }

        /** Holds what {@code plan} takes. A plan that lacks items anyway takes nothing more. */
        @Override
        public Object2LongMap<AEKey> shortfalls(BigPlan plan) {
            Object2LongOpenHashMap<AEKey> shortfalls = new Object2LongOpenHashMap<>();
            if (plan.is(BigPlan.SIMULATION)) {
                return shortfalls;
            }
            for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : plan.items().used().entries()) {
                if (!takes(entry.getKey(), entry.getValue().longValueExact())) {
                    shortfalls.put(entry.getKey(), held.amount(entry.getKey()));
                }
            }
            return shortfalls;
        }

        @Override
        public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> found) {
            return order.plan(new Object2LongOpenHashMap<>(caps), held);
        }

        /**
         * The plan to start, all it takes held; what is held beyond that goes back as it starts. One that lacks items, or that
         * did not get all it takes in as many plannings as an order has, holds nothing: AE2 says what is missing.
         */
        @Override
        public ICraftingPlan build(BigPlan plan) {
            if (plan.is(BigPlan.SIMULATION)) {
                dropped();
                StartPlans.tell(source, "aco.order.start_short", order.request().output());
                return order.build(plan);
            }
            ICraftingPlan built = order.build(plan);
            if (!takes(built.usedItems())) {
                dropped();
                return StartPlans.forget(built);
            }
            HELD.put(built, held);
            return built;
        }

        @Override
        public void dropped() {
            held.giveBack();
        }

        @Override
        public Executor server() {
            return order.server();
        }
    }
}