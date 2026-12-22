package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.core.AEConfig;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.runtime.PlanningVetoes;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;

/**
 * A normal order ({@code ICraftingService.beginCraftingCalculation}, at most {@link Integer#MAX_VALUE}) planned by
 * ACO's planner ({@link UnifiedPlanner#calculate}) instead of AE2's paced {@code CraftingCalculation}, where it stands
 * for it: either of AE2's strategies (CRAFT_LESS by binary search in the planner), on the stock AE2's calculation reads
 * for the requester ({@link NormalStock}: the cached inventory, a simulated extraction per key, or nothing without an
 * action source), with no planner policy (contract 4 splits are ACO's own orders' only), and no other mod's mixin that
 * changes what this branch skips ({@link PlanningVetoes}). The plan is built on a calculation AE2's constructor makes
 * without copying the network ({@link VmPlans}); AE2's own calculation is never run for an order taken here: a plan
 * ACO cannot make ends the order with an error ({@link NormalPlanFuture}). Only an order this branch does not take
 * (VM orders off, a veto, no requester, beyond {@link Integer#MAX_VALUE}) is AE2's alone, from the start.
 */
public final class NormalOrders {
    private NormalOrders() {
    }

    /** What {@code beginCraftingCalculation} was asked: the grid of its service, and its arguments but the strategy. */
    public record Request(IGrid grid, Level level, ICraftingSimulationRequester requester, GenericStack output) {
    }

    /** The order's plan as it will come from ACO's planner, or null when AE2 plans it itself (server thread). */
    public static Future<ICraftingPlan> begin(Request request, CalculationStrategy strategy) {
        if (!eligible(request, strategy)) {
            return null;
        }
        Order order = new Order(request, strategy);
        CompletableFuture<BigPlan> planning;
        try {
            planning = order.plan(null);
        } catch (RuntimeException snapshotFailed) {
            return CompletableFuture.failedFuture(PlanFailures.snapshot(request.output().what(),
                    request.output().amount(), snapshotFailed));
        }
        return NormalPlanFuture.start(order, planning);
    }

    /** Whether ACO's planner stands for AE2's calculation of the order. */
    static boolean eligible(Request request, CalculationStrategy strategy) {
        return AcoFlags.ENABLE_VM_ORDERS && strategy != null && request.requester() != null
                && normal(request.output().amount()) && allowed(request.grid());
    }

    /** The order as its future checks, plans again and builds it on the server thread. */
    private record Order(Request request, CalculationStrategy strategy) implements NormalOrder {
        /** The order planned from a snapshot taken now, no key above its amount in {@code caps} (null: none). */
        CompletableFuture<BigPlan> plan(Object2LongMap<AEKey> caps) {
            NormalStock stock = new NormalStock(strategy == CalculationStrategy.CRAFT_LESS,
                    request.requester().getActionSource(), caps);
            return UnifiedPlanner.calculate(request.grid(), request.output().what(),
                    BigInteger.valueOf(request.output().amount()), stock);
        }

        @Override
        public ICraftingPlan build(BigPlan plan) {
            return VmPlans.build(request, strategy, plan);
        }

        @Override
        public Object2LongMap<AEKey> shortfalls(BigPlan plan) {
            return UsedStockCheck.shortfalls(request.grid().getStorageService().getInventory(),
                    request.requester().getActionSource(), plan.items().used(),
                    AEConfig.instance().isCraftingSimulatedExtraction());
        }

        @Override
        public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
            return plan(caps);
        }

        @Override
        public Executor server() {
            return UnifiedPlanner.serverThread();
        }
    }

    /** A normal order's amount: 1 to {@link Integer#MAX_VALUE} (beyond it, ACO's own big orders). */
    private static boolean normal(long amount) {
        return amount > 0L && amount <= Integer.MAX_VALUE;
    }

    private static boolean allowed(IGrid grid) {
        int verdict = PlanningVetoes.verdict();
        return verdict == PlanningVetoes.CLEAR || verdict == PlanningVetoes.KNOWN_CPUS && knownCpus(grid);
    }

    /** Whether ACO runs every CPU of {@code grid} (an AE2 CPU, a quantum computer or one of its sub-CPUs). */
    private static boolean knownCpus(IGrid grid) {
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            if (UnifiedSubmit.host(cpu) == null) {
                return false;
            }
        }
        return true;
    }
}
