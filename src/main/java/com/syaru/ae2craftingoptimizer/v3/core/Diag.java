package com.syaru.ae2craftingoptimizer.v3.core;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * Opt-in counters ({@code -Daco.diag=true}), the one diagnostics sink of ACO: the gates, ledgers, waiting
 * mask and batch executor all count here. Every caller guards with {@link AcoFlags#ENABLE_DIAG}, so the
 * production build folds all of this away. Logged every 500 server ticks.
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
        SLOW_RESOLVES, SLOW_TAKES, BULK_PUSHES, PATTERN_PUSHES, BATCH_NEGATIVE_SKIPS,
        MASK_QUERIES, MASK_BLOCKED, MASK_SPECIAL, LEDGER_DELTAS, ADV_DIRECTIONAL_BATCHES, MATRIX_BATCHES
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

    /** A batch the executor pushed on the fast lane, of {@code copies} copies. */
    public static void fastBatch(long copies) {
        if (AcoFlags.ENABLE_DIAG) {
            add(Counter.BATCH_FAST_PASSES, 1);
            add(Counter.BATCH_COMPRESSED_PUSHES, copies);
        }
    }

    /** A waiting-mask dispatch check: whether it dispatched, and whether only a special waiter let it. */
    public static void maskQuery(boolean dispatched, boolean special) {
        add(Counter.MASK_QUERIES, 1);
        if (!dispatched) {
            add(Counter.MASK_BLOCKED, 1);
        } else if (special) {
            add(Counter.MASK_SPECIAL, 1);
        }
    }

    /** A call of {@code insertIntoCpus}: whether the waiting index would skip it. */
    public static void waitingCall(boolean eligible) {
        add(Counter.WAIT_CALLS, 1);
        add(Counter.WAIT_SKIP_ELIGIBLE, eligible ? 1 : 0);
    }

    /** The waiting index would have skipped a call that a CPU took something of. */
    public static void waitingFalseNegative() {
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
