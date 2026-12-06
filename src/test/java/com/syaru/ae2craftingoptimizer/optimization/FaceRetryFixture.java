package com.syaru.ae2craftingoptimizer.optimization;

public final class FaceRetryFixture {
    public static void main(String[] args) {
        Object item = new Object();
        Object other = new Object();
        Object oldSlot = new Object();
        Object replacement = new Object();
        var rejects = new DirectionInsertCache<Object, Object>();
        rejects.remember(item, 32, 10, oldSlot);
        rejects.remember(other, 1, 10, oldSlot);
        require(rejects.get(item, 32, 10) == oldSlot, "record the rejected amount for its own slot");
        require(rejects.get(item, 1, 10) == null, "another amount cannot inherit the rejection");
        require(rejects.get(item, 32, 11) == null, "zero insert expires at the next tick");
        rejects.invalidate();
        require(rejects.get(item, 32, 10) == null && rejects.get(other, 1, 10) == null,
                "slot change clears every rejection in the same tick");
        rejects.remember(item, 32, 10, replacement);
        require(rejects.get(item, 32, 10) == replacement, "replacement has its own live witness");

        var full = new FullFaceBackoff<Object>();
        long now = 100;
        for (int delay : new int[] {2, 4, 8, 16, 32, 64, 64}) {
            long deadline = full.recordFull(item, 32, now);
            require(deadline == now + delay, "exponential deadline");
            require(full.blocks(item, 32, deadline - 1), "full face skips until the deadline");
            require(!full.blocks(item, 32, deadline), "no signal still retries at its deadline");
            require(!full.blocks(other, 32, now) && !full.blocks(item, 1, now), "other offers may try normally");
            now = deadline;
        }
        long deadline = full.recordFull(item, 32, now);
        long revision = full.revision();
        full.clear();
        require(!full.blocks(item, 32, now) && !full.isCurrent(deadline, revision), "content event clears the delay now");
        require(full.recordFull(item, 32, now) == now + 2, "wake resets the exponent");

        ServerTickClock.reset();
        int[] wakes = {0};
        ServerTickClock.wakeAt(63, () -> wakes[0]++);
        for (int i = 0; i < 62; i++) ServerTickClock.advance();
        require(wakes[0] == 0, "alarm waits until one tick before the deadline");
        ServerTickClock.advance();
        require(wakes[0] == 1, "alarm wakes the provider before tick 64");
        ServerTickClock.wakeAt(90, () -> wakes[0]++);
        ServerTickClock.reset();
        for (int i = 0; i < 90; i++) ServerTickClock.advance();
        require(wakes[0] == 1, "server reset discards old alarms");
        System.out.println("Face rejection, event wake and 64-tick backoff fixtures passed");
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
