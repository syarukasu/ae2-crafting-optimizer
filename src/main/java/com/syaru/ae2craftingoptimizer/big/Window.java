package com.syaru.ae2craftingoptimizer.big;

/**
 * What a big order does next: run a window (a plan AE2 can execute unchanged), stage the requested
 * item's direct inputs first, wait for missing items or CPU space, or stop with an error.
 */
public record Window(int kind, BigPlan plan, BigCounter needs) {
    public static final int RUN = 0;
    public static final int STAGE = 1;
    public static final int MISSING = 2;
    public static final int CPU_TOO_SMALL = 3;
    public static final int TOO_COMPLEX = 4;
    public static final int UNSTAGEABLE = 5;

    static Window of(int kind, BigPlan plan) {
        return new Window(kind, plan, null);
    }
}
