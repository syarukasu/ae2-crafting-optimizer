package com.syaru.ae2craftingoptimizer.runtime;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * Opt-in counters ({@code -Daco.diag=true}). Every caller guards with {@link AcoFlags#ENABLE_DIAG}, so
 * the production build folds all of this away. Logged every 500 server ticks.
 */
public final class Diag {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int PERIOD = 500;
    private static final long[] COUNTS = new long[Counter.values().length];
    private static int ticks;

    private Diag() {
    }

    /** Named counters; the names are the log keys. */
    public enum Counter {
        WAIT_CALLS, WAIT_SKIP_ELIGIBLE, WAIT_FALSE_NEGATIVE,
        LEDGER_FULL_CELL_SCANS, LEDGER_CELL_SKIPS, LEDGER_DIRTY_KEYS, LEDGER_POLLED_MOUNTS,
        LEDGER_PERIODIC_RESYNCS, LEDGER_RECONCILE_ERRORS, LEDGER_BIGINT_ERRORS, LEDGER_SUBNET_SKIPS,
        LEDGER_SUBNET_JOURNALS, LEDGER_SUBNET_KEYS, LEDGER_SUBNET_SEEDS, LEDGER_SUBNET_CYCLES,
        BATCH_FAST_PASSES, BATCH_REPLAYS, BATCH_COMPRESSED_PUSHES, BATCH_SLOW_PASSES, BATCH_VERSION_SKIPS,
        BATCH_DORMANT_SKIPS,
        BATCH_FALSE_SKIPS, BATCH_REMAINDERS, BATCH_STOCK_ERRORS, BATCH_ENERGY_ERRORS, BATCH_DEMOTIONS,
        BATCH_DRIFTS, BATCH_STRANDED, GUARD_SKIPS,
        SLOW_RESOLVES, SLOW_TAKES, BULK_PUSHES, PATTERN_PUSHES,
        ORDER_LEDGER_BEFORE_UNIFIED, ORDER_LEDGER_AFTER_UNIFIED, ORDER_UNIFIED_SEES_LEDGER,
        ORDER_UNIFIED_BEFORE_LEDGER, ORDER_FRONT_BEFORE_UNIFIED, ORDER_FRONT_AFTER_UNIFIED, ORDER_SUBNET_READY,
        ORDER_SUBNET_BEHIND
    }

    public static void add(Counter counter, long amount) {
        COUNTS[counter.ordinal()] += amount;
    }

    /** Counts one {@code counter} when diagnostics are on. */
    public static void count(Counter counter) {
        if (AcoFlags.ENABLE_DIAG) {
            add(counter, 1);
        }
    }

    public static long get(Counter counter) {
        return COUNTS[counter.ordinal()];
    }

    static void waitingCall(boolean eligible) {
        add(Counter.WAIT_CALLS, 1);
        add(Counter.WAIT_SKIP_ELIGIBLE, eligible ? 1 : 0);
    }

    static void waitingFalseNegative() {
        add(Counter.WAIT_FALSE_NEGATIVE, 1);
    }

    /** Server tick end: logs and keeps the running totals. */
    public static void onServerTick() {
        if (++ticks % PERIOD != 0) {
            return;
        }
        StringBuilder line = new StringBuilder("ACO v2 diag @").append(ticks);
        for (Counter counter : Counter.values()) {
            line.append(' ').append(counter.name()).append('=').append(COUNTS[counter.ordinal()]);
        }
        LOG.info(line.toString());
    }
}
