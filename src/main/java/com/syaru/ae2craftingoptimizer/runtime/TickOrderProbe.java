package com.syaru.ae2craftingoptimizer.runtime;

/**
 * Diagnostics only ({@code -Daco.diag=true}): in which order, within one server tick, the ledger updates (AE2's
 * grid end tick), the standard fronts' ticks (their cancel checks) and the v3 engine's pushes
 * ({@code UnifiedTicker}) run, and whether a subnet's ledger was already brought up to date in the current
 * tick when a storage bus of another grid reads it. It writes nothing but {@link Diag} counters and its own
 * marks, so it changes no behaviour.
 *
 * <p>Ticks are told apart by {@link #serverTickStart}, called in the start phase of the server tick, and not
 * by AE2's tick counter: AE2 counts a tick at the end of its own end-phase handler, so an end-phase listener
 * that runs after AE2's sees the next tick's number while the ledgers of this tick saw the previous one.
 * Server thread only.</p>
 */
public final class TickOrderProbe {
    private static long generation;
    private static boolean unifiedRan;
    private static boolean ledgerRan;

    private TickOrderProbe() {
    }

    /** A server tick starts (its start phase): nothing of it has run yet. */
    public static void serverTickStart() {
        if (AcoFlags.ENABLE_DIAG) {
            generation++;
            unifiedRan = false;
            ledgerRan = false;
        }
    }

    /** The current server tick, as counted by {@link #serverTickStart}. */
    static long generation() {
        return generation;
    }

    /** A ledger update runs; {@code clock} remembers this tick for the storage buses that read it. */
    static void ledgerUpdate(LedgerClock clock) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(unifiedRan ? Diag.Counter.ORDER_LEDGER_AFTER_UNIFIED : Diag.Counter.ORDER_LEDGER_BEFORE_UNIFIED, 1);
            ledgerRan = true;
            clock.probed(generation);
        }
    }

    /** The v3 engine pushes ({@code UnifiedTicker.tick}). */
    public static void unifiedTick() {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(ledgerRan ? Diag.Counter.ORDER_UNIFIED_SEES_LEDGER : Diag.Counter.ORDER_UNIFIED_BEFORE_LEDGER, 1);
            unifiedRan = true;
        }
    }

    /** A standard front ticks (its cancel check, {@code Fronts.tick}). */
    public static void frontTick() {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(unifiedRan ? Diag.Counter.ORDER_FRONT_AFTER_UNIFIED : Diag.Counter.ORDER_FRONT_BEFORE_UNIFIED, 1);
        }
    }

    /** A storage bus reads a subnet ledger last updated in tick {@code updatedIn} ({@link #generation}). */
    static void subnetRead(long updatedIn) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(updatedIn == generation ? Diag.Counter.ORDER_SUBNET_READY : Diag.Counter.ORDER_SUBNET_BEHIND, 1);
        }
    }

    /** The server stops: the next world starts with no marks. */
    public static void reset() {
        generation = 0;
        unifiedRan = false;
        ledgerRan = false;
    }
}
