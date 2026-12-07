package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.TreeMap;
import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;

/** Optional counters collected in the fixed server-tick diagnostic window. */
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

    public static void listing(int rows) {
        var trace = ACTIVE.get();
        if (trace == null) return;
        count("listing.started", 1);
        count("listing.sourceRows", rows);
        var callers = StackWalker.getInstance().walk(frames -> frames
                .filter(frame -> switch (frame.getClassName()) {
                    case "appeng.me.storage.CompositeStorage$InventoryCache", "appeng.me.storage.MEInventoryHandler",
                            "appeng.me.service.StorageService", "com.syaru.ae2craftingoptimizer.integration.storage.StorageBusListing" -> true;
                    default -> false;
                }).map(frame -> frame.getClassName() + "#" + frame.getMethodName()).toList());
        String caller = callers.isEmpty() ? "other" : callers.get(0);
        count("listing.calls:" + caller, 1);
        count("listing.rows:" + caller, rows);
        String route = "other";
        for (String frame : callers) {
            if (frame.endsWith("StorageBusListing#freshListing")) { route = "nestedBus"; break; }
            if (frame.endsWith("$InventoryCache#update")) { route = "composite"; break; }
            if (frame.endsWith("StorageService#updateCachedStacks")) { route = "networkRoot"; break; }
        }
        count("listing.routeCalls." + route, 1);
        count("listing.routeRows." + route, rows);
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
