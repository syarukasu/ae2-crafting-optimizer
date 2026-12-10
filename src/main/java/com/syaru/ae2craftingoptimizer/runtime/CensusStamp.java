package com.syaru.ae2craftingoptimizer.runtime;

/**
 * When a grid's CPU census was last taken: a recount is due once per tick and after any job started,
 * finished or was restored anywhere (the server-wide epoch), or after the grid's CPU membership changed.
 */
final class CensusStamp {
    private static int epoch;

    private int seenEpoch = -1;
    private long seenTick = -1;

    /** A job started, finished or was restored somewhere: every grid recounts before its next skip. */
    static void bump() {
        epoch++;
    }

    /** This grid's CPU membership may have changed: recount before the next skip. */
    void invalidate() {
        seenEpoch = -1;
    }

    /** Whether a recount is due at {@code tick}; if so, the census is stamped as taken now. */
    boolean due(long tick) {
        if (seenEpoch == epoch && seenTick == tick) {
            return false;
        }
        seenEpoch = epoch;
        seenTick = tick;
        return true;
    }
}
