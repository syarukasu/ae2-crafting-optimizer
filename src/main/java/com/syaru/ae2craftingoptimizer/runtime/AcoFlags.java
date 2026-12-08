package com.syaru.ae2craftingoptimizer.runtime;

/**
 * The only switch board of ACO v2. Read once from system properties at class load, so a disabled
 * layer costs nothing after JIT constant folding.
 */
public final class AcoFlags {
    public static final boolean ENABLE_WAITING_MASK = flag("aco.waitingMask", true);
    public static final boolean ENABLE_FLAT_LEDGER = flag("aco.flatLedger", true);
    public static final boolean ENABLE_BATCH_EXECUTOR = flag("aco.batchExecutor", true);
    public static final boolean ENABLE_DIAG = flag("aco.diag", false);
    /** Upper bound in ticks for any cached "nothing changed" verdict (ledger cells, failed extractions). */
    public static final int RESYNC_TICKS = Integer.getInteger("aco.resyncTicks", 1200);

    private AcoFlags() {
    }

    private static boolean flag(String name, boolean fallback) {
        String value = System.getProperty(name);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
