package com.syaru.ae2craftingoptimizer.optimization.waiting;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.me.service.CraftingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Opt-in counters for the waiting-index gate ({@code -Daco.measure.waitingIndex=true}).
 *
 * <p>{@link #ENABLED} is a {@code static final} constant, so with the property unset the JIT folds
 * every branch below to the production result. When enabled, each would-be skip is confirmed by a
 * native {@code SIMULATE} insert so a false negative (the index skipped a key a CPU accepts) is
 * counted and the native path is kept for that call.</p>
 */
public final class WaitingIndexDiagnostics {
    public static final boolean ENABLED = Boolean.getBoolean("aco.measure.waitingIndex");
    private static final Logger LOGGER = LoggerFactory.getLogger("ACO/WaitingIndex");
    private static final int CALL = 0;
    private static final int BLOCKED = 1;
    private static final int SPECIAL_PASS = 2;
    private static final int INDEX_PASS = 3;
    private static final int FALSE_NEGATIVE = 4;
    private static final long REPORT_MASK = (1L << 16) - 1;
    private static final long[] COUNTS = new long[5];
    private static boolean probing;

    private WaitingIndexDiagnostics() {
    }

    /** The gate keeps the native path; returns false so callers can tail-call it. */
    static boolean passed(boolean special) {
        if (ENABLED) {
            count(special ? SPECIAL_PASS : INDEX_PASS);
        }
        return false;
    }

    /** The index found no waiter: true skips {@code insertIntoCpus}. */
    static boolean confirmSkip(CraftingService service, AEKey what, long amount) {
        if (!ENABLED) {
            return true;
        }
        if (probing) {
            return false;
        }
        probing = true;
        long accepted;
        try {
            accepted = service.insertIntoCpus(what, amount, Actionable.SIMULATE);
        } finally {
            probing = false;
        }
        count(accepted > 0 ? FALSE_NEGATIVE : BLOCKED);
        return accepted <= 0;
    }

    /** Snapshot of {call, blocked, specialPass, indexPass, falseNegative} (fixtures). */
    public static long[] snapshot() {
        return COUNTS.clone();
    }

    private static void count(int outcome) {
        COUNTS[outcome]++;
        if ((++COUNTS[CALL] & REPORT_MASK) == 0 || outcome == FALSE_NEGATIVE) {
            LOGGER.info("waiting index calls={} blocked={} specialPass={} indexPass={} falseNegative={}",
                    COUNTS[CALL], COUNTS[BLOCKED], COUNTS[SPECIAL_PASS], COUNTS[INDEX_PASS], COUNTS[FALSE_NEGATIVE]);
        }
    }
}
