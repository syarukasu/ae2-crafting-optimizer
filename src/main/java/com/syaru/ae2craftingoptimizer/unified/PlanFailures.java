package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.big.BigPlan;

/**
 * Why a normal order could not be planned ({@link NormalPlanFuture}): each failure becomes the exception that ends the
 * order's future (AE2's crafting menu shows it) and one warning in the log, thinned per key and reason
 * ({@link FailureLog}), so that a requester asking again and again does not flood it. AE2's own calculation never takes
 * the order instead.
 */
final class PlanFailures {
    private static final FailureLog LOG = FailureLog.standard();

    private PlanFailures() {
    }

    /** Whether ACO can build {@code plan} as AE2's: its amounts known and every one within a long. */
    static boolean buildable(BigPlan plan) {
        return plan != null && plan.known() && plan.is(BigPlan.LONG_SAFE);
    }

    /** {@code plan} cannot be built as AE2's: stale, beyond a long, or none at all. */
    static RuntimeException declined(BigPlan plan) {
        String what = plan == null ? "?" : plan.amount() + " x " + plan.what();
        return failure(what, reason(plan), null);
    }

    /** {@code STALE} or {@code WIDE} (not long-safe), or {@code NONE} without a plan. */
    static String reason(BigPlan plan) {
        if (plan == null) {
            return "NONE";
        }
        return plan.is(BigPlan.STALE) ? "STALE" : "WIDE";
    }

    /** Building {@code plan} as AE2's threw {@code failed}. */
    static RuntimeException build(BigPlan plan, Throwable failed) {
        return failure(plan.amount() + " x " + plan.what(), "BUILD " + failed.getClass().getSimpleName(), failed);
    }

    /** The planning itself ended with {@code error} (not a cancel). */
    static RuntimeException planning(Throwable error) {
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        return failure("?", "PLANNING " + cause.getClass().getSimpleName(), cause);
    }

    /** The grid's stock could not be read for the order's snapshot: the order ends before it is planned. */
    static RuntimeException snapshot(Object what, long amount, Throwable error) {
        return failure(amount + " x " + what, "SNAPSHOT " + error.getClass().getSimpleName(), error);
    }

    /** The order {@code output} was asked with arguments a plan cannot be made of ({@code reason}). */
    static RuntimeException arguments(Object output, String reason) {
        return failure(String.valueOf(output), reason, null);
    }

    /** {@code plan} counted on {@code keys} keys the network gives less of: planned again, round {@code round}. */
    static void replanned(BigPlan plan, int keys, int round) {
        LOG.debug(plan.what() + " x" + plan.amount(), "ACO: the network gives less of " + keys
                + " key(s) than the plan takes, planned again on what it gives (round " + round + ")");
    }

    private static RuntimeException failure(String what, String reason, Throwable cause) {
        String message = "ACO could not plan " + what + ": " + describe(reason);
        LOG.warn(what + '|' + reason, message, cause);
        return new IllegalStateException(message, cause);
    }

    private static String describe(String reason) {
        return switch (reason) {
            case "STALE" -> "the network's patterns kept changing while it was planned (STALE)";
            case "WIDE" -> "an amount of the plan is beyond what AE2's plan holds (WIDE)";
            default -> reason;
        };
    }
}
