package com.syaru.ae2craftingoptimizer.runtime;

/**
 * The periodic resync schedule and the storage version of one ledger. The version changes whenever
 * the grid's published inventory changes (AE2's own update or the ledger's); values are unique
 * server-wide, so versions of two grids never compare equal.
 */
final class LedgerClock {
    private static long counter;
    private long nextResyncTick = Long.MIN_VALUE;
    private long version = next();

    private static synchronized long next() {
        counter++;
        return counter;
    }

    /** Whether a periodic resync is due at {@code tick}; schedules the next one if so. */
    boolean resyncDue(long tick) {
        if (tick < nextResyncTick) {
            return false;
        }
        nextResyncTick = tick + AcoFlags.RESYNC_TICKS;
        return true;
    }

    void restart() {
        nextResyncTick = Long.MIN_VALUE;
    }

    void changed() {
        version = next();
    }

    long version() {
        return version;
    }
}
