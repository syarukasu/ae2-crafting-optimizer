package com.syaru.ae2craftingoptimizer.runtime;

/** Where a recorded push may be replayed: in bulk through a verified sink, or only by vanilla. */
public sealed interface DispatchLane permits DispatchLane.FastBatch, DispatchLane.LegacySlow {
    /** The single shared slow lane. */
    LegacySlow SLOW = new LegacySlow();

    /** A flat pattern pushed through one direct-insertable target. */
    record FastBatch(FlatPattern pattern, DirectBatchSink sink) implements DispatchLane {
    }

    /** Everything else: AE2 keeps doing it one push at a time. */
    record LegacySlow() implements DispatchLane {
    }
}
