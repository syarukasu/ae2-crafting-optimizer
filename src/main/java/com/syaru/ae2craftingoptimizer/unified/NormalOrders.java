package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.GenericStack;
import appeng.core.AEConfig;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.runtime.PlanningVetoes;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;

/**
 * A normal order ({@code ICraftingService.beginCraftingCalculation}, at most {@link Integer#MAX_VALUE}) planned on the
 * DAG VM ({@link UnifiedPlanner#calculate}) instead of AE2's paced {@code CraftingCalculation}, where the VM stands for
 * it: AE2's strategy without crafting less, a calculation that plans on the network's cached inventory itself (an
 * action source, no simulated extraction per key), no planner policy registered (contract 4 splits are ACO's own
 * orders' only), and no other mod's mixin that changes what this branch skips ({@link PlanningVetoes}). AE2's
 * constructor still makes the order's {@code CraftingCalculation} (other mods' constructor hooks run): the VM's plan is
 * built on it ({@link VmPlans}), and a plan the VM cannot stand for (too complex, not long-safe) is left to it: it runs
 * as AE2 would have run it, on its own snapshot ({@link NormalPlanFuture}). Any other order is AE2's alone.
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
        CraftingCalculation job = new CraftingCalculation(request.level(), request.grid(), request.requester(),
                request.output(), strategy);
        CompletableFuture<BigPlan> planning;
        try {
            planning = UnifiedPlanner.calculate(request.grid(), request.output().what(),
                    BigInteger.valueOf(request.output().amount()));
        } catch (RuntimeException snapshotFailed) {
            return null;
        }
        return NormalPlanFuture.start(job, planning);
    }

    /** Whether the DAG VM stands for AE2's calculation of the order. */
    static boolean eligible(Request request, CalculationStrategy strategy) {
        return AcoFlags.ENABLE_VM_ORDERS && strategy == CalculationStrategy.REPORT_MISSING_ITEMS
                && normal(request.output().amount()) && cachedStock(request.requester())
                && AcoV5.registry().plannerPolicies().isEmpty() && allowed(request.grid());
    }

    /** A normal order's amount: 1 to {@link Integer#MAX_VALUE} (beyond it, ACO's own big orders). */
    private static boolean normal(long amount) {
        return amount > 0L && amount <= Integer.MAX_VALUE;
    }

    /** AE2 plans on the cached inventory as it is: with an action source and no simulated extraction per key. */
    private static boolean cachedStock(ICraftingSimulationRequester requester) {
        return requester != null && requester.getActionSource() != null
                && !AEConfig.instance().isCraftingSimulatedExtraction();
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
