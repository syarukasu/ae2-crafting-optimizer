package com.syaru.ae2craftingoptimizer.optimization;

import com.syaru.ae2craftingoptimizer.AE2CraftingOptimizer;
import java.util.HashMap;
import java.util.Map;

/** Opt-in attribution at the actual extraction decision. Only reads class identity. */
public final class MaterialExecutionTrace {
    public static final boolean ENABLED = Boolean.getBoolean("aco.measure.materialGateTrace");
    private static final Map<String, Long> COUNTS = new HashMap<>();
    private static final Map<String, Integer> TYPES = new HashMap<>();

    private MaterialExecutionTrace() {}

    public static synchronized void record(String reason, Object pattern, Object source) {
        long count = COUNTS.merge(reason, 1L, Long::sum);
        if ((count & (count - 1)) == 0) {
            AE2CraftingOptimizer.LOGGER.info("ACO material gate reason={} count={} pattern={} inventory={}",
                    reason, count, type(pattern), type(source));
        }
        if (TYPES.size() < 64) {
            String type = type(pattern);
            if (TYPES.putIfAbsent(type, 1) == null) {
                AE2CraftingOptimizer.LOGGER.info("ACO material pattern={} firstReason={} inventory={}",
                        type, reason, type(source));
            }
        }
    }

    private static String type(Object value) {
        return value == null ? "<null>" : value.getClass().getName();
    }
}
