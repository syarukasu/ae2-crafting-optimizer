package com.syaru.ae2craftingoptimizer.optimization;

import java.util.Comparator;
import java.util.PriorityQueue;

public final class ServerTickClock {
    private record ScheduledWake(long at, Runnable action) {}
    private static final PriorityQueue<ScheduledWake> wakes =
            new PriorityQueue<>(Comparator.comparingLong(ScheduledWake::at));
    private static volatile long tick;
    private static volatile long startedAtNanos = System.nanoTime();

    private ServerTickClock() {
    }

    public static long currentTick() {
        return tick;
    }

    /** ACOのServerTick START listenerが観測した、現在tickの単調時刻を返す。 */
    public static long startedAtNanos() {
        return startedAtNanos;
    }

    public static void advance() {
        startedAtNanos = System.nanoTime();
        tick = tick == Long.MAX_VALUE ? 1L : tick + 1L;
        while (!wakes.isEmpty() && wakes.peek().at <= tick) wakes.remove().action.run();
    }

    /** Called only on the server thread. */
    public static void wakeAt(long at, Runnable action) {
        wakes.add(new ScheduledWake(at, action));
    }

    public static void reset() {
        wakes.clear();
        tick = 0L;
        startedAtNanos = System.nanoTime();
    }
}
