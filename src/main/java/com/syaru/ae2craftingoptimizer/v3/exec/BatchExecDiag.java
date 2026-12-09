package com.syaru.ae2craftingoptimizer.v3.exec;

/** Diagnostic counters for {@link BatchExecutor}. */
public final class BatchExecDiag {
    /** What {@link #count} records. */
    enum Counter { VERSION_SKIP, NEGATIVE_SKIP, FAST_BATCH, SLOW_PATH }

    private long fastBatchCalls;
    private long compressedExecutions;
    private long slowPathCalls;
    private long inventoryVersionSkips;
    private long negativeCacheSkips;

    public void recordFastBatch(final long batchSize) {
        this.fastBatchCalls++;
        this.compressedExecutions += batchSize;
    }

    public void recordSlowPath() {
        this.slowPathCalls++;
    }

    public void recordInventoryVersionSkip() {
        this.inventoryVersionSkips++;
    }

    public void recordNegativeCacheSkip() {
        this.negativeCacheSkips++;
    }

    public long fastBatchCalls() {
        return this.fastBatchCalls;
    }

    public long compressedExecutions() {
        return this.compressedExecutions;
    }

    public long slowPathCalls() {
        return this.slowPathCalls;
    }

    public long inventoryVersionSkips() {
        return this.inventoryVersionSkips;
    }

    public long negativeCacheSkips() {
        return this.negativeCacheSkips;
    }

    /** Records {@code counter} on {@code diag}; nothing when diagnostics are off ({@code diag} null). */
    static void count(final BatchExecDiag diag, final Counter counter, final long batch) {
        if (diag == null) {
            return;
        }
        switch (counter) {
            case VERSION_SKIP -> diag.recordInventoryVersionSkip();
            case NEGATIVE_SKIP -> diag.recordNegativeCacheSkip();
            case FAST_BATCH -> diag.recordFastBatch(batch);
            default -> diag.recordSlowPath();
        }
    }
}
