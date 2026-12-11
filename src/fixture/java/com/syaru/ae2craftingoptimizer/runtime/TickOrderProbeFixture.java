package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * 3.0.1 item 7.0: the tick order probe ({@link TickOrderProbe}) classifies, within one server tick, the ledger
 * updates, the standard fronts' ticks and the v3 engine's pushes by the order they run in, and a subnet read by
 * whether the subnet's ledger was updated in the same tick. Ticks are told apart by the start phase, never by a
 * tick number, so a tick number that runs ahead (AE2 counts at the end of its own end handler), wraps or repeats
 * changes nothing.
 *
 * <p>Runs with {@code -Daco.diag=true}.</p>
 */
public final class TickOrderProbeFixture {
    private static final LedgerClock CLOCK = new LedgerClock();

    private TickOrderProbeFixture() {
    }

    public static void main(String[] args) {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true");
        ledgerFrontThenUnified();
        unifiedThenLedgerAndFront();
        subnetReadyAndBehind();
        resetForgetsTheMarks();
        System.out.println("Tick order probe fixture passed");
    }

    private static void ledgerFrontThenUnified() {
        long[] before = snapshot();
        TickOrderProbe.serverTickStart();
        TickOrderProbe.ledgerUpdate(CLOCK);
        TickOrderProbe.frontTick();
        TickOrderProbe.unifiedTick();
        expect(before, Diag.Counter.ORDER_LEDGER_BEFORE_UNIFIED, 1, "ledger before unified");
        expect(before, Diag.Counter.ORDER_FRONT_BEFORE_UNIFIED, 1, "front before unified");
        expect(before, Diag.Counter.ORDER_UNIFIED_SEES_LEDGER, 1, "unified sees the ledger");
        expect(before, Diag.Counter.ORDER_LEDGER_AFTER_UNIFIED, 0, "no ledger after unified");
        expect(before, Diag.Counter.ORDER_FRONT_AFTER_UNIFIED, 0, "no front after unified");
        expect(before, Diag.Counter.ORDER_UNIFIED_BEFORE_LEDGER, 0, "no unified before the ledger");
    }

    /** The order of a listener that runs before AE2's end handler; the next tick starts clean. */
    private static void unifiedThenLedgerAndFront() {
        long[] before = snapshot();
        TickOrderProbe.serverTickStart();
        TickOrderProbe.unifiedTick();
        TickOrderProbe.ledgerUpdate(CLOCK);
        TickOrderProbe.ledgerUpdate(CLOCK);
        TickOrderProbe.frontTick();
        expect(before, Diag.Counter.ORDER_UNIFIED_BEFORE_LEDGER, 1, "unified before the ledger");
        expect(before, Diag.Counter.ORDER_LEDGER_AFTER_UNIFIED, 2, "two ledgers after unified");
        expect(before, Diag.Counter.ORDER_FRONT_AFTER_UNIFIED, 1, "front after unified");
        before = snapshot();
        TickOrderProbe.serverTickStart();
        TickOrderProbe.ledgerUpdate(CLOCK);
        expect(before, Diag.Counter.ORDER_LEDGER_BEFORE_UNIFIED, 1, "a new tick starts before unified");
        expect(before, Diag.Counter.ORDER_LEDGER_AFTER_UNIFIED, 0, "the last tick's push is forgotten");
    }

    private static void subnetReadyAndBehind() {
        long[] before = snapshot();
        TickOrderProbe.serverTickStart();
        long now = TickOrderProbe.generation();
        TickOrderProbe.ledgerUpdate(CLOCK);
        check(CLOCK.probedIn() == now, "the ledger remembers this tick");
        TickOrderProbe.subnetRead(now);
        TickOrderProbe.subnetRead(now - 1);
        TickOrderProbe.subnetRead(Long.MIN_VALUE);
        TickOrderProbe.subnetRead(Long.MAX_VALUE);
        expect(before, Diag.Counter.ORDER_SUBNET_READY, 1, "subnet updated in this tick");
        expect(before, Diag.Counter.ORDER_SUBNET_BEHIND, 3, "subnet not updated in this tick");
    }

    private static void resetForgetsTheMarks() {
        TickOrderProbe.serverTickStart();
        TickOrderProbe.unifiedTick();
        TickOrderProbe.reset();
        check(TickOrderProbe.generation() == 0, "reset clears the tick count");
        long[] before = snapshot();
        TickOrderProbe.ledgerUpdate(CLOCK);
        expect(before, Diag.Counter.ORDER_LEDGER_BEFORE_UNIFIED, 1, "reset forgets the push");
    }

    private static long[] snapshot() {
        Diag.Counter[] counters = Diag.Counter.values();
        long[] values = new long[counters.length];
        for (Diag.Counter counter : counters) {
            values[counter.ordinal()] = Diag.get(counter);
        }
        return values;
    }

    private static void expect(long[] before, Diag.Counter counter, long delta, String what) {
        long actual = Diag.get(counter) - before[counter.ordinal()];
        check(actual == delta, what + ": expected " + delta + ", was " + actual);
    }
}
