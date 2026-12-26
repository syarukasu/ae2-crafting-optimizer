package com.syaru.ae2craftingoptimizer.compat.thunderbolt;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import com.mojang.logging.LogUtils;
import com.moakiee.thunderbolt.api.crafting.ICraftingPlanningService;
import com.moakiee.thunderbolt.api.crafting.PlanningChoice;
import com.moakiee.thunderbolt.core.crafting.plan.LoopCraftingPlan;
import java.util.List;
import org.slf4j.Logger;

/**
 * Thunderbolt 2 (2.0.0-beta.2) lets the players of a network choose what plans its orders: AE2's calculation or engines
 * of its own, tried in turn. It asks its grid service for the choice where AE2 starts a calculation; ACO asks the same.
 * Called only where Thunderbolt's mixin is on AE2's calculation: no class of it is loaded without it.
 */
public final class ThunderboltPlans {
    private static final Logger LOG = LogUtils.getLogger();

    private ThunderboltPlans() {
    }

    /** Whether AE2's calculation alone is chosen for {@code grid}; not where the choice cannot be read. */
    public static boolean standard(IGrid grid) {
        try {
            return Links.standard(grid);
        } catch (RuntimeException | LinkageError unreadable) {
            LOG.debug("ACO cannot read which planner Thunderbolt has chosen: the order stays AE2's", unreadable);
            return false;
        }
    }

    /**
     * {@code plan} as Thunderbolt hands on every plan of AE2's calculation: one that crafts patterns only its own CPUs may
     * run is wrapped, so that no other CPU takes it; any other is {@code plan} itself.
     */
    public static ICraftingPlan finished(ICraftingPlan plan) {
        return Links.finished(plan);
    }

    /** Linked only where Thunderbolt 2 is there. */
    private static final class Links {
        private Links() {
        }

        static boolean standard(IGrid grid) {
            List<PlanningChoice> choices = grid.getService(ICraftingPlanningService.class).resolve();
            return choices.size() == 1 && PlanningChoice.VANILLA.equals(choices.get(0));
        }

        static ICraftingPlan finished(ICraftingPlan plan) {
            return LoopCraftingPlan.wrapIfNeeded(plan);
        }
    }
}
