package com.syaru.ae2craftingoptimizer.runtime.target;

import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;

/**
 * Counts the changes of what a machine holds, and of how much it may hold, so that what was seen of it stands for as long
 * as the count does. Noted by any thread that works the machine, each change counted, and seen by the server thread from then on.
 */
public final class Changes {
    private static final AtomicIntegerFieldUpdater<Changes> COUNT = AtomicIntegerFieldUpdater.newUpdater(Changes.class, "count");
    private volatile int count;

    public void note() {
        COUNT.incrementAndGet(this);
    }

    public int count() {
        return count;
    }

    /** A machine, a slot or a tank that notes its changes once it is told where (a mixin). */
    public interface Teller {
        /** Where its changes are noted, or null. */
        Changes aco$changes();

        void aco$tells(Changes changes);
    }
}
