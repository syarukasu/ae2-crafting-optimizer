package com.syaru.ae2craftingoptimizer.runtime.ledger;

/**
 * Where one ledger stands: its pass (0 while not in use, so that the next update starts from scratch), the
 * mount generation it last saw, the cascade depth of its running update (0 when none; a pull that finds one
 * running closes a cycle), the cascade ({@link PullCascade}) it was last brought up to date in, and, when an
 * update of it lay on a cycle of storage buses, the mount epoch and the tick until which it stays out of use.
 */
final class LedgerPulse {
    private long pass;
    private int mountGeneration;
    private int depth;
    private long cascade;
    private long cycleEpoch = Long.MIN_VALUE;
    private long cycleUntil = Long.MIN_VALUE;

    long pass() {
        return pass;
    }

    long nextPass() {
        pass++;
        return pass;
    }

    /** The ledger is not in use or AE2's own update ran; the next update starts from scratch. */
    void invalidate() {
        pass = 0;
    }

    /** The ledger starts from scratch: the next mount table is a change. */
    void restart() {
        mountGeneration = Integer.MIN_VALUE;
    }

    /** Whether the mount table moved since the last call; remembers {@code generation}. */
    boolean mountsMoved(int generation) {
        if (generation == mountGeneration) {
            return false;
        }
        mountGeneration = generation;
        return true;
    }

    /** An update starts at cascade depth {@code at}. */
    void begin(int at) {
        depth = at;
    }

    /** The update ended in cascade {@code stamp}, normally or not. */
    void end(long stamp) {
        depth = 0;
        cascade = stamp;
    }

    /** The update lay on a cycle: out of use in mount epoch {@code epoch} until tick {@code until}. */
    void onCycle(long epoch, long until) {
        cycleEpoch = epoch;
        cycleUntil = until;
    }

    /** Whether the ledger stays out of use at {@code tick} in mount epoch {@code epoch} (found on a cycle). */
    boolean cyclic(long epoch, long tick) {
        return epoch == cycleEpoch && tick < cycleUntil;
    }

    boolean updating() {
        return depth != 0;
    }

    /** The cascade depth of the running update. */
    int depth() {
        return depth;
    }

    /** Whether the ledger is in use and was brought up to date in cascade {@code stamp}. */
    boolean served(long stamp) {
        return pass != 0 && cascade == stamp;
    }
}
