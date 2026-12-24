package com.syaru.ae2craftingoptimizer.runtime.bulk;

import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;

/** A push target that can take whole copies of a {@link FlatPattern#direct} pattern at once. */
public interface DirectBatchSink {
    /** The largest {@code k <= limit} for which every key of {@code k} copies fits entirely. */
    long probeMaxBatches(FlatPattern pattern, long limit);

    /**
     * Whether {@link #insertBatches} may start: the sink knows the side a remainder is sent to and
     * nothing waits in the provider's send list.
     */
    boolean ready();

    /**
     * Inserts {@code copies} copies. {@link Outcome#COMPLETE}: all taken. {@link
     * Outcome#PARTIAL_QUEUED}: a remainder, which a successful probe rules out, joined the
     * provider's send list with the send list's side set, exactly as AE2 handles one; the inputs are
     * committed. {@link Outcome#REFUSED}: nothing inserted or queued; the caller keeps the inputs
     * and the push counts as refused.
     */
    Outcome insertBatches(FlatPattern pattern, long copies);

    /**
     * The keys the last {@link #insertBatches} began to hand over, in key order. Should it throw, the keys
     * before the last of them went whole into the target or the send list, the last may have gone in part,
     * and the keys after it never left the caller.
     */
    int keysReached();

    /** Packed position of the target block, used to keep two replays off one target. */
    long targetPos();

    /** Exact outcome of a direct batch insertion into a pattern provider's adjacent target. */
    enum Outcome {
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
}
