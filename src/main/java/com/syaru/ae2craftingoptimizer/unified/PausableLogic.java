package com.syaru.ae2craftingoptimizer.unified;

/**
 * A CPU logic whose craft the player can pause from the CPU's screen (AE2-UELM). While a craft runs as a v3 job, the
 * logic keeps for it what AE2-UELM keeps in its own job. Server thread only.
 */
public interface PausableLogic {
    /** Whether the player paused the craft the logic fronts. */
    boolean aco$paused();

    /** Whether the player paused the job the logic runs itself. */
    boolean aco$ownPaused();

    /** The craft the logic fronts from now on is paused, or not. */
    void aco$pause(boolean paused);

    /** Whether the player paused the job {@code logic} runs itself; never where AE2 has no such button. */
    static boolean ownPaused(FrontLogic logic) {
        return logic instanceof PausableLogic pausable && pausable.aco$ownPaused();
    }

    /** {@code logic} fronts another craft from now on, paused or not. */
    static void began(FrontLogic logic, boolean paused) {
        if (logic instanceof PausableLogic pausable) {
            pausable.aco$pause(paused);
        }
    }
}
