package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.runtime.PlanningVetoes;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;

/**
 * A normal order ({@code ICraftingService.beginCraftingCalculation}, at most {@link Integer#MAX_VALUE}) planned on the
 * DAG VM ({@link UnifiedPlanner#calculate}) instead of AE2's paced {@code CraftingCalculation}, where the VM stands for
 * it: either of AE2's strategies (CRAFT_LESS by AE2's binary search on the VM), on the stock AE2's calculation reads
 * for the requester ({@link NormalStock}: the cached inventory, a simulated extraction per key, or nothing without an
 * action source), with no planner policy (contract 4 splits are ACO's own orders' only), and no other mod's mixin that
 * changes what this branch skips ({@link PlanningVetoes}). Nothing of AE2's calculation is made up front: the VM's plan is built on a calculation AE2's
 * constructor makes without copying the network ({@link VmPlans}), and only a plan the VM cannot stand for (too
 * complex, not long-safe) makes AE2's own calculation, then, on the stock as it is then ({@link NormalPlanFuture}), as
 * a stale snapshot makes the VM plan again on a fresh one. Any other order is AE2's alone.
 */
public final class NormalOrders {
    private NormalOrders() {
    }

    /** What {@code beginCraftingCalculation} was asked: the grid of its service, and its arguments but the strategy. */
    public record Request(IGrid grid, Level level, ICraftingSimulationRequester requester, GenericStack output) {
    }

    /** The order's plan as it will come from the DAG VM, or null when AE2 plans it itself (server thread). */
    public static Future<ICraftingPlan> begin(Request request, CalculationStrategy strategy) {
        if (!eligible(request, strategy)) {
            return null;
        }
        CompletableFuture<BigPlan> planning;
        try {
            planning = UnifiedPlanner.calculate(request.grid(), request.output().what(),
                    BigInteger.valueOf(request.output().amount()), new NormalStock(
                            strategy == CalculationStrategy.CRAFT_LESS, request.requester().getActionSource()));
        } catch (RuntimeException snapshotFailed) {
            return null;
        }
        return NormalPlanFuture.start(new Order(request, strategy), planning);
    }

    /** Whether the DAG VM stands for AE2's calculation of the order. */
    static boolean eligible(Request request, CalculationStrategy strategy) {
        return AcoFlags.ENABLE_VM_ORDERS && strategy != null && request.requester() != null
                && normal(request.output().amount()) && allowed(request.grid());
    }

    /** The order as its future builds or hands it to AE2 on the server thread. */
    private record Order(Request request, CalculationStrategy strategy) implements NormalOrder {
        @Override
        public ICraftingPlan build(BigPlan plan) {
            return VmPlans.build(request, strategy, plan);
        }

        @Override
        public CraftingCalculation ae2() {
            return new CraftingCalculation(request.level(), request.grid(), request.requester(), request.output(),
                    strategy);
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
