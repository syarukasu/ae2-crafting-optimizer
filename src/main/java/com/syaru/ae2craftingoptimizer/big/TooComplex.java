package com.syaru.ae2craftingoptimizer.big;

/** The plan needs more node requests than the budget allows (AE2 would loop just as long). */
public final class TooComplex extends Exception {
    static final TooComplex INSTANCE = new TooComplex();
    private static final long serialVersionUID = 1L;

    private TooComplex() {
        super("crafting plan exceeds the step budget", null, false, false);
    }
}
