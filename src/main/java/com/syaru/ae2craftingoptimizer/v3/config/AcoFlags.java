package com.syaru.ae2craftingoptimizer.v3.config;

/**
 * Compile-time / startup-time feature gates for the ACO v3 unified engine.
 *
 * <p>All boolean flags are {@code static final} so the JIT completely eliminates
 * diagnostic branches from hot paths when {@link #ENABLE_DIAG} is {@code false}. Each boolean accepts
 * both its {@code aco.*} name and its {@code aco.v3.*} name, in that order, exactly as the runtime
 * layer's {@link com.syaru.ae2craftingoptimizer.v3.config.AcoFlags} reads them, so one switch turns a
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

    /**
     * Runs standard crafts (terminal, export bus, requesters) on the v3 engine; off, every standard craft
     * stays on its CPU's own logic.
     */
    public static final boolean ENABLE_STANDARD_V3 =
            readBool("aco.standardV3", "aco.v3.enableStandard", true);

    /**
     * Plans the orders AE2's own calculation would plan (terminal, export bus, interface: {@code
     * beginCraftingCalculation}) with ACO's planner, AE2's calculation kept for whatever ACO cannot plan
     * exactly; off, every such order is AE2's calculation.
     */
    public static final boolean ENABLE_NORMAL_PLANNER =
            readBool("aco.normalPlanner", "aco.v3.enableNormalPlanner", true);

    /**
     * Upper bound in ticks for any cached "nothing changed" verdict (ledger cells, failed extractions); 0
     * or less resyncs every time.
     */
    public static final int RESYNC_TICKS = Integer.getInteger("aco.resyncTicks", 1200);

    /** Enables diagnostic counters and independent BigInteger truth verification. */
    public static final boolean ENABLE_DIAG =
            readBool("aco.diag", "aco.v3.enableDiag", false);

    /**
     * Initial size of the per-tick negative cache of refused (provider, pattern) pairs; it grows as
     * needed. No count of pushes or passes per tick is ever capped.
     */
    public static final int NEGATIVE_CACHE_CAPACITY =
            readPositiveInt("aco.v3.negativeCacheCapacity", 256);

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
