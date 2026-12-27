package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.core.AEConfig;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.runtime.audit.PlanningVetoes;
import com.syaru.ae2craftingoptimizer.unified.returns.HeldStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;

/**
 * A normal order ({@code ICraftingService.beginCraftingCalculation}, any positive long) planned by
 * ACO's planner ({@link UnifiedPlanner#calculate}) instead of AE2's paced {@code CraftingCalculation}, where it stands
 * for it: either of AE2's strategies (CRAFT_LESS by binary search in the planner), on the stock AE2's calculation reads
 * for the requester ({@link NormalStock}: the cached inventory, a simulated extraction per key, or nothing without an
 * action source), split as the registered planner policies say (contract 4), and no other mod's mixin that
 * changes what this branch skips, or does so on the order's network ({@link PlanningVetoes}, {@link PlanningTerms}).
 * The plan is built on a calculation AE2's constructor makes
 * without copying the network ({@link VmPlans}); AE2's own calculation is never run for an order taken here: a plan
 * ACO cannot make ends the order with an error ({@link NormalPlanFuture}), and so does an order whose arguments cannot
 * be planned (no strategy, no positive amount). An order with no requester has no action source: it plans on no stock
 * (every input crafted or missing) and asks the network nothing before it is built ({@link UsedStockCheck}). Only an order a veto leaves to AE2 is AE2's alone, from
 * the start: no amount, setting or failure sends an order to AE2's calculation.
 */
public final class NormalOrders {
    private NormalOrders() {
    }

    /** What {@code beginCraftingCalculation} was asked: the grid of its service, and its arguments but the strategy. */
    public record Request(IGrid grid, Level level, ICraftingSimulationRequester requester, GenericStack output) {
    }

    /**
     * The order's plan as it will come from ACO's planner, or null when a veto, or a requester that is not on the network,
     * leaves the order to AE2 from the start (server thread).
     */
    public static Future<ICraftingPlan> begin(Request request, CalculationStrategy strategy) {
        if (!connected(request) || !PlanningTerms.allow(PlanningVetoes.gate(), request.grid())) {
            return null;
        }
        String invalid = invalid(request, strategy);
        if (invalid != null) {
            return CompletableFuture.failedFuture(PlanFailures.arguments(request.output(), invalid));
        }
        Order order = new Order(request, strategy, System.nanoTime());
        CompletableFuture<BigPlan> planning;
        try {
            planning = order.plan(null, null);
        } catch (RuntimeException snapshotFailed) {
            return CompletableFuture.failedFuture(PlanFailures.snapshot(request.output().what(),
                    request.output().amount(), snapshotFailed));
        }
        return NormalPlanFuture.start(order, planning);
    }

    /**
     * Whether the requester stands on the network it orders from. AE2 looks for patterns through the requester's own node
     * alone ({@code ICraftingSimulationRequester.getGridNode}): without one it finds none, and on another network that
     * one's. Such an order is AE2's.
     */
    private static boolean connected(Request request) {
        if (request.requester() == null) {
            return true;
        }
        IGridNode node = request.requester().getGridNode();
        return node != null && node.getGrid() == request.grid();
    }

    /** What in the order's arguments cannot be planned, or null. */
    private static String invalid(Request request, CalculationStrategy strategy) {
        if (strategy == null) {
            return "NO STRATEGY";
        }
        return request.output().amount() > 0L ? null : "AMOUNT " + request.output().amount();
    }

    /** The action source of {@code request}'s requester: null with no requester (or none of its own). */
    private static IActionSource source(Request request) {
        return request.requester() == null ? null : request.requester().getActionSource();
    }

    /** The order as its future checks, plans again and builds it on the server thread. */
    record Order(Request request, CalculationStrategy strategy, long asked) implements NormalPlanFuture.Order {
        /**
         * The order planned from a snapshot taken now, with what is {@code held} for it (null: nothing) and no key above its
         * amount in {@code caps} (null: none).
         */
        CompletableFuture<BigPlan> plan(Object2LongMap<AEKey> caps, HeldStock held) {
            NormalStock stock = new NormalStock(strategy == CalculationStrategy.CRAFT_LESS, source(request), caps, held);
            return UnifiedPlanner.calculate(request.grid(), request.output().what(),
                    BigInteger.valueOf(request.output().amount()), stock);
        }

        @Override
        public ICraftingPlan build(BigPlan plan) {
            return StartPlans.keep(PlanningTerms.finished(PlanningVetoes.gate(), VmPlans.build(request, strategy, plan)),
                    System.nanoTime() - asked);
        }

        @Override
        public Object2LongMap<AEKey> shortfalls(BigPlan plan) {
            return UsedStockCheck.shortfalls(request.grid().getStorageService().getInventory(),
                    source(request), plan.items().used(),
                    AEConfig.instance().isCraftingSimulatedExtraction());
        }

        @Override
        public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
            return plan(caps, null);
        }

        @Override
        public Executor server() {
            return UnifiedPlanner.serverThread();
        }
    }
}
