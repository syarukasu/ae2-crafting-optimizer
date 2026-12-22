package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import java.math.BigInteger;
import java.util.List;

/**
 * The planner sessions other mods' policies opened for a calculation (contract 4, {@link AcoPlannerSession}): which
 * outputs they control, and how they split the demand of one between its patterns ({@link RecipePolicies}).
 */
final class PolicySessions {
    private final List<AcoPlannerSession> sessions;

    PolicySessions(List<AcoPlannerSession> opened) {
        this.sessions = List.copyOf(opened);
    }

    boolean any() {
        return !sessions.isEmpty();
    }

    boolean controls(AEKey key) {
        for (AcoPlannerSession session : sessions) {
            if (session.isControlledOutput(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * How the first session that controls {@code what} splits {@code demand} of it between the
     * {@code candidates} patterns (output amounts by pattern), or null when no session controls it.
     */
    AcoDistributionPlan distribution(AEKey what, BigInteger demand, List<Object> candidates,
            AcoPlannerSession.StockReader stock) {
        for (AcoPlannerSession session : sessions) {
            AcoDistributionPlan plan = session.isControlledOutput(what)
                    ? session.distributeDemand(what, demand, candidates, stock).orElse(null) : null;
            if (plan != null && !plan.isEmpty()) {
                return plan;
            }
        }
        return null;
    }
}
