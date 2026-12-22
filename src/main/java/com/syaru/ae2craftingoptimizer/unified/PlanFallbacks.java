package com.syaru.ae2craftingoptimizer.unified;

import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import org.slf4j.Logger;

/**
 * Why a normal order's VM plan was not taken and AE2's own calculation plans the order ({@link NormalPlanFuture}): a
 * plan the VM cannot stand for (too complex, stale, beyond a long) is logged at debug level, or at info level with
 * diagnostics on ({@code -Daco.diag=true}); a plan or planning that failed is always logged, as one line.
 */
final class PlanFallbacks {
    private static final Logger LOG = LogUtils.getLogger();

    private PlanFallbacks() {
    }

    /** The VM's plan does not stand for AE2's calculation of the order: the reason is logged. */
    static void declined(BigPlan plan) {
        String format = "ACO: AE2 plans the order {} x{} itself, the VM's plan is {}";
        Object what = plan == null ? "?" : plan.what();
        Object amount = plan == null ? "?" : plan.amount();
        if (AcoFlags.ENABLE_DIAG) {
            LOG.info(format, what, amount, reason(plan));
        } else {
            LOG.debug(format, what, amount, reason(plan));
        }
    }

    /** {@code TOO_COMPLEX}, {@code STALE} or {@code WIDE} (not long-safe), or {@code NONE} without a plan. */
    static String reason(BigPlan plan) {
        if (plan == null) {
            return "NONE";
        }
        if (plan.is(BigPlan.TOO_COMPLEX)) {
            return "TOO_COMPLEX";
        }
        return plan.is(BigPlan.STALE) ? "STALE" : "WIDE";
    }

    /** Building the VM's plan as AE2's threw {@code failed}; AE2 plans the order itself. */
    static void failed(BigPlan plan, Throwable failed) {
        LOG.warn("ACO: the VM's plan of {} x{} could not be built as AE2's, AE2 plans the order itself: {}",
                plan.what(), plan.amount(), failed.toString());
    }

    /** The VM's planning of the order ended with {@code error}; AE2 plans the order itself. */
    static void planningFailed(Throwable error) {
        LOG.warn("ACO: the VM's planning of an order failed, AE2 plans the order itself: {}", error.toString());
    }
}
