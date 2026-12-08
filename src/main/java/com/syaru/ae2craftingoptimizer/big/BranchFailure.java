package com.syaru.ae2craftingoptimizer.big;

/** {@code CraftBranchFailure}: a branch could not get what it needs. */
final class BranchFailure extends Exception {
    static final BranchFailure INSTANCE = new BranchFailure();
    private static final long serialVersionUID = 1L;

    private BranchFailure() {
        super("crafting branch failed", null, false, false);
    }
}
