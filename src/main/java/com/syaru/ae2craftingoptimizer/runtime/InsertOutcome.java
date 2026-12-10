package com.syaru.ae2craftingoptimizer.runtime;

/** Exact outcome of a direct batch insertion into a pattern provider's adjacent target. */
public enum InsertOutcome {
    /** Every key of every batch was inserted directly into the target with zero remainder. */
    COMPLETE,
    /**
     * At least part of the batch entered the target; the short remainder was queued into the
     * provider's {@code sendList} with a valid {@code sendDirection} so AE2 flushes it safely.
     * Inputs are committed and the provider is now busy for the rest of the tick.
     */
    PARTIAL_QUEUED,
    /**
     * Nothing was inserted and nothing was queued into {@code sendList} (provider already had
     * pending sends or key 0 accepted 0). Caller must NOT deduct CPU inputs or advance the task.
     */
    REFUSED
}
