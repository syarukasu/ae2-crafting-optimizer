package com.syaru.ae2craftingoptimizer.runtime;

/** A push target that can take whole copies of a {@link FlatPattern} at once. */
public interface DirectBatchSink {
    /** The largest {@code k <= limit} for which every key of {@code k} copies fits entirely. */
    long probeMaxBatches(FlatPattern pattern, long limit);

    /**
     * Inserts {@code copies} copies; a remainder, which a successful probe rules out, joins the
     * provider's send list exactly as AE2 handles one. Returns whether everything was inserted.
     */
    boolean insertBatches(FlatPattern pattern, long copies);

    /** Packed position of the target block, used to keep two replays off one target. */
    long targetPos();
}
