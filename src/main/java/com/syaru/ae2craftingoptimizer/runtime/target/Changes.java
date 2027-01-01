package com.syaru.ae2craftingoptimizer.runtime.target;

/**
 * Counts the changes of what a machine holds, and of how much it may hold, so that what was seen of it stands for as long
 * as the count does. Noted by whichever thread works the machine, read by the server thread once that work is done.
 */
public final class Changes {
    private int count;

    public void note() {
        count++;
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
