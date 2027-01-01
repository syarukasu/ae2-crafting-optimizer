package com.syaru.ae2craftingoptimizer.runtime.target;

import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;

/** Changes noted by several threads at once are all counted, and seen by a thread that waits for none of them. */
public final class ChangesFixture {
    private static final int THREADS = 4;
    private static final int NOTES = 250_000;

    private ChangesFixture() {
    }

    public static void main(String[] args) throws InterruptedException {
        Changes changes = new Changes();
        Thread[] threads = new Thread[THREADS];
        for (int i = 0; i < THREADS; i++) {
            threads[i] = new Thread(() -> {
                for (int note = 0; note < NOTES; note++) {
                    changes.note();
                }
            });
            threads[i].start();
        }
        long end = System.nanoTime() + 20_000_000_000L;
        while (changes.count() == 0 && System.nanoTime() < end) {
            Thread.onSpinWait();
        }
        FixtureSupport.check(changes.count() > 0, "a change noted by another thread is seen");
        for (Thread thread : threads) {
            thread.join();
        }
        FixtureSupport.check(changes.count() == THREADS * NOTES, "every change is counted: " + changes.count());
        System.out.println("Changes fixture passed (" + changes.count() + " changes noted by " + THREADS + " threads, none lost)");
    }
}
