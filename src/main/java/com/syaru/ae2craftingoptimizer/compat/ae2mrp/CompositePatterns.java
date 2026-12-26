package com.syaru.ae2craftingoptimizer.compat.ae2mrp;

import appeng.api.networking.IGrid;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerPolicySpi;
import com.syaru.ae2mrp.pattern.CompositeServiceAccess;
import java.util.List;
import org.slf4j.Logger;

/**
 * AE2 Patterns' (ae2mrp 0.1.3) composite patterns: a pattern that crafts nothing itself and says how what it makes is
 * spread over other patterns. AE2's calculation heeds it through the mod's mixins, ACO's planner through the planner policy
 * the mod registers (API v5, contract 4). Called only where those mixins are on AE2's planning: no class of the mod is
 * loaded without it.
 */
public final class CompositePatterns {
    /** The id AE2 Patterns registers its planner policy under. */
    private static final String POLICY = "ae2mrp:composite_policy";
    private static final Logger LOG = LogUtils.getLogger();

    private CompositePatterns() {
    }

    /**
     * Whether ACO may plan an order of {@code grid} that came past the mod's own hook: with the mod's policy among
     * {@code policies} always, as the mod hands on only what the policy says in full and plans the rest itself; else only
     * where there is no composite pattern.
     */
    public static boolean heeded(IGrid grid, List<AcoPlannerPolicySpi> policies) {
        for (AcoPlannerPolicySpi policy : policies) {
            if (POLICY.equals(policy.id())) {
                return true;
            }
        }
        return none(grid);
    }

    /** Whether no provider of {@code grid} offers a composite pattern; not where the mod does not say. */
    public static boolean none(IGrid grid) {
        try {
            return Links.none(grid);
        } catch (RuntimeException | LinkageError unreadable) {
            LOG.debug("ACO cannot read whether a network has composite patterns: the order stays AE2's", unreadable);
            return false;
        }
    }

    /** Linked only where AE2 Patterns is there. */
    private static final class Links {
        private Links() {
        }

        static boolean none(IGrid grid) {
            return grid.getCraftingService() instanceof CompositeServiceAccess access && !access.ae2mrp$hasControls();
        }
    }
}
