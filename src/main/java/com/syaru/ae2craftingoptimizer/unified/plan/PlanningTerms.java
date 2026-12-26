package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.compat.ae2mrp.CompositePatterns;
import com.syaru.ae2craftingoptimizer.compat.thunderbolt.ThunderboltPlans;
import com.syaru.ae2craftingoptimizer.runtime.audit.PlanningGate;
import com.syaru.ae2craftingoptimizer.runtime.audit.PlanningTerm;
import com.syaru.ae2craftingoptimizer.unified.exec.AddOns;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import org.slf4j.Logger;

/** Asks a network, at every order, for what the mixins of other mods ask of it ({@link PlanningTerm}). Server thread. */
final class PlanningTerms {
    private static final Logger LOG = LogUtils.getLogger();

    private PlanningTerms() {
    }

    /** Whether {@code gate} leaves the orders of {@code grid} to ACO's planner. */
    static boolean allow(PlanningGate gate, IGrid grid) {
        return gate.allows(term -> asked(term, grid));
    }

    private static boolean asked(PlanningTerm term, IGrid grid) {
        boolean holds = holds(term, grid);
        if (!holds) {
            LOG.debug("ACO leaves an order to AE2's calculation: {} does not hold for its network", term);
        }
        return holds;
    }

    private static boolean holds(PlanningTerm term, IGrid grid) {
        return switch (term) {
            case KNOWN_CPUS -> knownCpus(grid);
            case THUNDERBOLT_STANDARD -> ThunderboltPlans.standard(grid);
            case NO_COMPOSITES -> CompositePatterns.heeded(grid, AddOns.registry().plannerPolicies());
        };
    }

    /** Whether ACO runs every CPU of {@code grid} (an AE2 CPU, a quantum computer or one of its sub-CPUs). */
    private static boolean knownCpus(IGrid grid) {
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            if (UnifiedHost.of(cpu) == null) {
                return false;
            }
        }
        return true;
    }

    /** ACO's {@code plan} after what the mods behind {@code gate} do to every plan AE2's calculation ends with. */
    static ICraftingPlan finished(PlanningGate gate, ICraftingPlan plan) {
        return gate.terms().contains(PlanningTerm.THUNDERBOLT_STANDARD) ? ThunderboltPlans.finished(plan) : plan;
    }
}
