package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.Arrays;

/**
 * A block of the last rounds of a {@link RecipeJobRun}: how much each key the job holds changed over it, and how many
 * crafts each process ran in it.
 */
final class RecipeJobBlock {
    private final BigInteger[] held;
    private final BigInteger[] change;
    private final BigInteger[] all;

    /** An empty block, after which the job holds {@code held}. */
    RecipeJobBlock(BigInteger[] held, int procs) {
        this.held = held.clone();
        this.change = new BigInteger[held.length];
        this.all = new BigInteger[procs];
        Arrays.fill(change, BigInteger.ZERO);
        Arrays.fill(all, BigInteger.ZERO);
    }

    /** Takes in {@code round}, the round before the block. */
    void add(RecipeJobRound round) {
        for (int node = 0; node < held.length; node++) {
            change[node] = held[node].subtract(round.start(node));
        }
        for (int proc = 0; proc < all.length; proc++) {
            all[proc] = all[proc].add(round.runs(proc));
        }
    }

    /** How much the job's holding of {@code node}'s key changed over the block. */
    BigInteger change(int node) {
        return change[node];
    }

    /** The crafts {@code proc} ran in the block. */
    BigInteger all(int proc) {
        return all[proc];
    }

    int procs() {
        return all.length;
    }

    /** Whether the block ran a craft. */
    boolean ran() {
        for (BigInteger runs : all) {
            if (runs.signum() > 0) {
                return true;
            }
        }
        return false;
    }
}
