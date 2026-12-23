package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * One round of a {@link RecipeJobRun}: what the job held before it, what each process had run before it and ran in it,
 * and what each slot's node held when its process asked how many crafts it allows.
 */
final class RecipeJobRound {
    private final BigInteger[] start;
    private final BigInteger[] before;
    private final BigInteger[] runs;
    private final BigInteger[] seen;

    RecipeJobRound(BigInteger[] start, BigInteger[] before, BigInteger[] runs, BigInteger[] seen) {
        this.start = start.clone();
        this.before = before.clone();
        this.runs = runs.clone();
        this.seen = seen.clone();
    }

    /** What the job held of {@code node}'s key before the round. */
    BigInteger start(int node) {
        return start[node];
    }

    /** The crafts {@code proc} had run before the round. */
    BigInteger before(int proc) {
        return before[proc];
    }

    int procs() {
        return runs.length;
    }

    /** The crafts {@code proc} ran in the round. */
    BigInteger runs(int proc) {
        return runs[proc];
    }

    /** What slot {@code edge}'s node held when its process asked in the round (or last before it). */
    BigInteger seen(int edge) {
        return seen[edge];
    }
}
