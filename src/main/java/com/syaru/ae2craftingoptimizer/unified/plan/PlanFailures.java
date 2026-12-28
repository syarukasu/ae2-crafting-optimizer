package com.syaru.ae2craftingoptimizer.unified.plan;

import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.slf4j.Logger;

/**
 * Why a normal order could not be planned ({@link NormalPlanFuture}): each failure becomes the exception that ends the
 * order's future (AE2's crafting menu shows it) and one warning in the log, thinned per key and reason
 * ({@link Log}), so that a requester asking again and again does not flood it. AE2's own calculation never takes
 * the order instead.
 */
final class PlanFailures {
    private static final Log LOG = Log.standard();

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

    /** Checking {@code plan} against the network, or planning its order again after that, threw {@code failed}. */
    static RuntimeException replanning(BigPlan plan, Throwable failed) {
        return failure(plan.amount() + " x " + plan.what(), "REPLANNING " + failed.getClass().getSimpleName(), failed);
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

    /**
     * A log of failures thinned per key: the first failure of a key is written, then at most one per {@link #interval}
     * with how many of the same key were left out since. The keys remembered are bounded ({@link #MAX_KEYS}, the least
     * recently failed forgotten first), so a stream of distinct failures never grows the log's memory.
     */
    static final class Log {
        /** The most keys remembered at once. */
        static final int MAX_KEYS = 256;
        private static final Logger LOG = LogUtils.getLogger();
        private static final long MINUTE = 60_000_000_000L;
        private final Map<String, long[]> seen = new LinkedHashMap<>(16, 0.75f, true);
        private final LongSupplier clock;
        private final long interval;
        private final Sink sink;

        /** Where a written line goes. */
        interface Sink {
            void write(boolean warn, String line, Throwable cause);
        }

        Log(LongSupplier clock, long interval, Sink sink) {
            this.clock = clock;
            this.interval = interval;
            this.sink = sink;
        }

        /** The server's log, a minute between two lines of one key. */
        static Log standard() {
            return new Log(System::nanoTime, MINUTE, Log::slf4j);
        }

        private static void slf4j(boolean warn, String line, Throwable cause) {
            if (!warn) {
                LOG.debug(line);
            } else if (cause == null) {
                LOG.warn(line);
            } else {
                LOG.warn(line + " (" + cause + ')');
            }
        }

        /** A warning of {@code key}, written unless one of the same key was written less than an interval ago. */
        void warn(String key, String line, Throwable cause) {
            write(true, key, line, cause);
        }

        /** A debug line of {@code key}, thinned the same way. */
        void debug(String key, String line) {
            write(false, key, line, null);
        }

        private synchronized void write(boolean warn, String key, String line, Throwable cause) {
            long now = clock.getAsLong();
            long[] state = seen.get(key);
            if (state != null && now - state[0] < interval) {
                state[1]++;
                return;
            }
            long left = state == null ? 0 : state[1];
            seen.put(key, new long[] {now, 0});
            trim();
            sink.write(warn, left == 0 ? line : line + " (" + left + " more of the same since the last line)", cause);
        }

        private void trim() {
            while (seen.size() > MAX_KEYS) {
                seen.remove(seen.keySet().iterator().next());
            }
        }

        /** How many keys are remembered. */
        synchronized int size() {
            return seen.size();
        }
    }
}
