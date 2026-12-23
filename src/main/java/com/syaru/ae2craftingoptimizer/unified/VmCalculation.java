package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;

/**
 * The calculation a normal order's VM plan is built on ({@link VmPlans}): made by AE2's own constructor (other mods'
 * constructor hooks run as for AE2's), and reading, as a calculation that ran, the simulation and multiple path flags
 * of the plan, so that AE2's {@code buildCraftingPlan} and every hook on it see the flags of the plan being built. It
 * is never run: its requester has no action source, so AE2's constructor copies no network inventory into it. Making
 * it is O(1) however deep the order's patterns go: AE2's constructor (15.4.10) makes the root node of its tree alone,
 * asking the crafting service about the output key only, and a node makes its children only when the tree is
 * requested, which a calculation that is never run never is.
 */
final class VmCalculation extends CraftingCalculation {
    private final boolean simulation;
    private final boolean paths;

    VmCalculation(NormalOrders.Request request, CalculationStrategy strategy, BigPlan plan) {
        super(request.level(), request.grid(), new Unsourced(request.requester()), request.output(), strategy);
        this.simulation = plan.is(BigPlan.SIMULATION);
        this.paths = plan.is(BigPlan.MULTIPLE_PATHS);
    }

    @Override
    public boolean isSimulation() {
        return simulation;
    }

    @Override
    public boolean hasMultiplePaths() {
        return paths;
    }

    /** The VM planned the order; this calculation only carries its plan. */
    @Override
    public ICraftingPlan run() {
        throw new IllegalStateException("a VM plan's calculation is not run");
    }

    /** The order's requester (null: none) without its action source: AE2's constructor then reads no stock. */
    private record Unsourced(ICraftingSimulationRequester requester) implements ICraftingSimulationRequester {
        @Override
        public IActionSource getActionSource() {
            return null;
        }

        @Override
        public IGridNode getGridNode() {
            return requester == null ? null : requester.getGridNode();
        }
    }
}
