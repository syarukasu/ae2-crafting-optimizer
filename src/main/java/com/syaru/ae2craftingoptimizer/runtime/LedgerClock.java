package com.syaru.ae2craftingoptimizer.runtime;

import java.util.Arrays;

/**
 * The periodic resync schedule and the storage versions of one ledger: the version of the whole grid
 * and the version of each key ({@link KeyIndex#GLOBAL} id). The grid version changes whenever its
 * published inventory or the truth behind it changes; a key's version changes only when that key's
 * published amount or true sum changes (a saturated infinity row that grows included), or when every
 * key may have changed (the ledger restarts, or AE2's own update runs). Values are drawn from one
 * server-wide counter, so a version never repeats and versions of two grids never compare equal.
 */
final class LedgerClock {
    private static long counter;
    private long nextResyncTick = Long.MIN_VALUE;
    private long version = next();
    private long epoch = version;
    private long[] keys = new long[64];
    /** Diagnostics: the server tick of the last update ({@link TickOrderProbe#generation}). */
    private long probedIn = Long.MIN_VALUE;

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

    /** The ledger starts from scratch: every key may have changed. */
    void restart() {
        nextResyncTick = Long.MIN_VALUE;
        changedAll();
    }

    /** Every key may have changed (AE2's own update ran, or the ledger is not in use). */
    void changedAll() {
        version = next();
        epoch = version;
    }

    /** The key of {@link KeyIndex#GLOBAL} id {@code keyId} changed. */
    void changed(int keyId) {
        if (keyId >= keys.length) {
            keys = Arrays.copyOf(keys, Math.max(keyId + 1, keys.length * 2));
        }
        version = next();
        keys[keyId] = version;
    }

    long version() {
        return version;
    }

    /** Diagnostics: the ledger updates in server tick {@code generation}. */
    void probed(long generation) {
        probedIn = generation;
    }

    /** Diagnostics: the server tick of the last update. */
    long probedIn() {
        return probedIn;
    }

    /** The version of one key: it moves when the key changes or every key may have. */
    long version(int keyId) {
        return Math.max(epoch, keyId >= 0 && keyId < keys.length ? keys[keyId] : 0L);
    }
}
