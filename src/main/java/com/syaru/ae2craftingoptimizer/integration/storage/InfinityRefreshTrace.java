package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.TreeMap;
import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;

/** Optional server-tick diagnostics for the Infinity listing and publication paths. */
public final class InfinityRefreshTrace {
    public static final int TICKS = Integer.getInteger("aco.measure.infinityRefreshTraceTicks", 0);
    private static final ThreadLocal<Trace> ACTIVE = new ThreadLocal<>();

    private InfinityRefreshTrace() {}

    public static void start(int tick) {
        if (tick == 1) ACTIVE.set(new Trace());
    }

    public static void end(int tick) {
        if (tick != TICKS) return;
        var trace = ACTIVE.get();
        ACTIVE.remove();
        if (trace == null) return;
        AE2CraftingOptimizer.LOGGER.info("ACO_INFINITY_TRACE tick={} {}", tick, trace.counts);
    }

    public static boolean decline(String reason, Object owner) {
        if (TICKS > 0) {
            var trace = ACTIVE.get();
            if (trace != null) trace.counts.merge(reason + ":" + (owner == null ? "null" : owner.getClass().getName()), 1L, Long::sum);
        }
        return false;
    }

    public static void count(String name, long amount) {
        if (TICKS > 0) {
            var trace = ACTIVE.get();
            if (trace != null) trace.counts.merge(name, amount, Long::sum);
        }
    }

    private static final class Trace {
        final TreeMap<String, Long> counts = new TreeMap<>();
    }
}
