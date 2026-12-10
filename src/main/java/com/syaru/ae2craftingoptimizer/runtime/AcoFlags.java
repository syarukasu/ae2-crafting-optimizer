package com.syaru.ae2craftingoptimizer.runtime;

/**
 * Unified switch board for ACO 3.x runtime layers.
 *
 * <p>Accepts both legacy {@code aco.*} and {@code aco.v3.*} system properties so enabling
 * diagnostics via {@code -Daco.diag=true} or {@code -Daco.v3.enableDiag=true} activates both
 * runtime and v3 core diagnostics consistently with zero JIT overhead when disabled.
 */
public final class AcoFlags {
    public static final boolean ENABLE_WAITING_MASK = flag("aco.waitingMask", "aco.v3.enableWaitingMask", true);
    public static final boolean ENABLE_FLAT_LEDGER = flag("aco.flatLedger", "aco.v3.enableFlatLedger", true);
    public static final boolean ENABLE_BATCH_EXECUTOR = flag("aco.batchExecutor", "aco.v3.enableBatchExec", true);
    public static final boolean ENABLE_DIAG = flag("aco.diag", "aco.v3.enableDiag", false);
    /** Upper bound in ticks for any cached "nothing changed" verdict (ledger cells, failed extractions). */
    public static final int RESYNC_TICKS = Integer.getInteger("aco.resyncTicks", 1200);

    private AcoFlags() {
    }

    private static boolean flag(String primary, String alias, boolean fallback) {
        String value = System.getProperty(primary);
        if (value != null && !value.isEmpty()) {
            return Boolean.parseBoolean(value);
        }
        String alt = System.getProperty(alias);
        return alt == null || alt.isEmpty() ? fallback : Boolean.parseBoolean(alt);
    }
}
