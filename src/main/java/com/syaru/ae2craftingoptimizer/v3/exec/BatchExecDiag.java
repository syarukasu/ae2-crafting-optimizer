package com.syaru.ae2craftingoptimizer.v3.exec;

/** Diagnostic counters for {@link BatchExecutor}. */
public final class BatchExecDiag {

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
}
