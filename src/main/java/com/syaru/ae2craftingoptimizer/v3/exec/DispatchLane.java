package com.syaru.ae2craftingoptimizer.v3.exec;

/**
 * Strict 95/5 lane classification for pattern dispatch.
 */
public enum DispatchLane {
    /** Pure processing / direct-sink pattern eligible for N-way zero-alloc batch execution. */
    FAST_BATCH,
    /** Special 5% pattern (custom AE2 crafting logic, tools, foreign hooks) routed to vanilla AE2. */
    SLOW_AE2
}
