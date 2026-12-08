package com.syaru.ae2craftingoptimizer.v3.config;

/**
 * Compile-time / startup-time feature gates for the ACO v3 unified engine.
 *
 * <p>All boolean flags are {@code static final} so the JIT completely eliminates
 * diagnostic branches from hot paths when {@link #ENABLE_DIAG} is {@code false}. Each boolean accepts
 * both its {@code aco.*} name and its {@code aco.v3.*} name, in that order, exactly as the runtime
 * layer's {@link com.syaru.ae2craftingoptimizer.runtime.AcoFlags} reads them, so one switch turns a
 * layer on or off in both.
 */
public final class AcoFlags {

    /** Enables O(1) CPU waiting bitmask short-circuiting (M2). */
    public static final boolean ENABLE_WAITING_MASK =
            readBool("aco.waitingMask", "aco.v3.enableWaitingMask", true);

    /** Enables differential flat network ledger and infinity cell binding (M3). */
    public static final boolean ENABLE_FLAT_LEDGER =
            readBool("aco.flatLedger", "aco.v3.enableFlatLedger", true);

    /** Enables unified N-way batch executor and watchdog guards (M5). */
    public static final boolean ENABLE_BATCH_EXEC =
            readBool("aco.batchExecutor", "aco.v3.enableBatchExec", true);

    /** Enables diagnostic counters and independent BigInteger truth verification. */
    public static final boolean ENABLE_DIAG =
            readBool("aco.diag", "aco.v3.enableDiag", false);

    /**
     * Hard per-tick budget for slow-path pushPattern invocations per CPU.
     * Prevents 180s Watchdog stalls on high-ops quantum computers when targets stall.
     */
    public static final int SLOW_PATH_TICK_BUDGET =
            readPositiveInt("aco.v3.slowPathTickBudget", 64);

    /** Maximum number of distinct rejected (provider, target) pairs tracked per tick. */
    public static final int NEGATIVE_CACHE_CAPACITY =
            readPositiveInt("aco.v3.negativeCacheCapacity", 256);

    /**
     * Hard per-tick cap on executor passes over a job's tasks, so a target that accepts only a sliver
     * per push can never turn a huge operation budget into an unbounded loop.
     */
    public static final int PASS_TICK_BUDGET =
            readPositiveInt("aco.v3.passTickBudget", 64);

    /**
     * Ticks of work a job draws from the network at once: inputs are taken as they are needed, never
     * a whole order up front, so a CPU never holds more than a few ticks of materials.
     */
    public static final long DRAW_TICKS =
            readPositiveInt("aco.v3.drawTicks", 4);

    private AcoFlags() {
    }

    private static boolean readBool(final String primary, final String alias, final boolean defaultValue) {
        final String raw = System.getProperty(primary);
        if (raw != null && !raw.isEmpty()) {
            return Boolean.parseBoolean(raw);
        }
        final String alt = System.getProperty(alias);
        return alt == null || alt.isEmpty() ? defaultValue : Boolean.parseBoolean(alt);
    }

    private static int readPositiveInt(final String key, final int defaultValue) {
        final String raw = System.getProperty(key);
        if (raw == null || raw.isEmpty()) {
            return defaultValue;
        }
        try {
            final int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (final NumberFormatException ignored) {
            return defaultValue;
        }
    }
}
