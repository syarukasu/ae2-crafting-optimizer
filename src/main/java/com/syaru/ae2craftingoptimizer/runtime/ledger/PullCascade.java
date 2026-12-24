package com.syaru.ae2craftingoptimizer.runtime.ledger;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;

/**
 * One cascade of ledger updates: a top-level update (AE2's {@code updateCachedStacks} of one grid) and every
 * update it pulls on the grids its storage buses read ({@link FlatNetworkLedger#pull}). Within a cascade every
 * grid is brought up to date at most once, since a ledger update only reads mounts.
 *
 * <p>A cycle of storage buses is closed when a pull finds its ledger's update running, or when a listing reaches
 * the network storage of a grid whose ledger update is listing its mounts (that storage is marked in use as AE2's
 * own listing marks it, {@code LedgerHost.Mounts#aco$ledgerListing}). Every update from the running one's depth up to
 * the current one lies on the cycle (the cycle floor). None of them publishes: each falls back to AE2's own
 * update, whose in-use mark makes the listing of a cycle exact, and stays there until some grid mounts or
 * unmounts (the mount epoch moves) or {@link AcoFlags#RESYNC_TICKS} pass. Grids that only read a cycle are not on
 * it: they list the edge, which AE2's in-use marks make exact. Every exit, normal or not, restores the depth and
 * the floor, so an exception leaves no cascade behind. Server thread only.</p>
 */
public final class PullCascade {
    /** Pulls nested deeper than this list instead, so a long chain never deepens the stack. */
    static final int MAX_DEPTH = 16;
    private static final int NO_CYCLE = Integer.MAX_VALUE;

    private static int depth;
    private static long stamp;
    private static long tick;
    private static long mountEpoch;
    private static int cycleFloor = NO_CYCLE;

    private PullCascade() {
    }

    /** A ledger update starts; a top-level one opens a new cascade at {@code now}. Returns its depth. */
    static int enter(long now) {
        if (depth == 0) {
            stamp++;
            tick = now;
            cycleFloor = NO_CYCLE;
        }
        depth++;
        return depth;
    }

    /** The ledger update that {@link #enter} opened has ended, normally or not. */
    static void exit() {
        if (cycleFloor >= depth) {
            cycleFloor = NO_CYCLE;
        }
        depth--;
    }

    /** The current cascade; a ledger updated in it is up to date for the rest of it. */
    static long stamp() {
        return stamp;
    }

    /** The tick of the current cascade, for the ledgers it pulls. */
    static long tick() {
        return tick;
    }

    /** Whether a pull from here would nest too deep. */
    static boolean tooDeep() {
        return depth >= MAX_DEPTH;
    }

    static long mountEpoch() {
        return mountEpoch;
    }

    /** The update at {@code running} was reached again: every update from there up lies on a cycle. */
    static void closeCycle(int running) {
        if (running > 0) {
            cycleFloor = Math.min(cycleFloor, running);
        }
    }

    /**
     * A listing reached the network storage of a grid whose ledger update, at cascade depth {@code running}, is
     * listing its mounts: the listing came back to it, so that update and every update above it lie on a cycle.
     */
    public static void listedWhileListing(int running) {
        closeCycle(running);
    }

    /** Whether the update at {@code at} lies on a cycle. */
    static boolean cyclicAt(int at) {
        return cycleFloor <= at;
    }

    /** The tick until which a ledger found on a cycle at {@code now} stays out of use unless a mount moves. */
    static long retryAt(long now) {
        return now > Long.MAX_VALUE - AcoFlags.RESYNC_TICKS ? Long.MAX_VALUE : now + AcoFlags.RESYNC_TICKS;
    }

    /** Some grid mounted or unmounted an inventory: ledgers found on a cycle are tried again. */
    public static void mountsChanged() {
        mountEpoch++;
    }
}
