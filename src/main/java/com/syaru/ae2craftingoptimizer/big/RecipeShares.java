package com.syaru.ae2craftingoptimizer.big;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * How a pass with shares splits a key's demand between its patterns ({@link RecipePass}): each process's share of
 * what the key's processes made in the plans the shares come from ({@link RecipeMix}), the items it makes per process.
 * A key none of whose processes made anything there gives all to the pattern the last plan chose for it.
 */
final class RecipeShares {
    private final double[] made;
    private final int[] chosen;
    /** The items are to be made as they are, the last pattern making the rest, and not in proportion. */
    private final boolean whole;

    /** Shares by {@code made}, the items per process, else {@code chosen}, the pattern per node (both copied). */
    RecipeShares(double[] made, int[] chosen) {
        this(made, chosen, false);
    }

    private RecipeShares(double[] made, int[] chosen, boolean whole) {
        this.made = made.clone();
        this.chosen = chosen.clone();
        this.whole = whole;
    }

    /** Shares that give each process the items {@code made} says, and the last of a key the rest ({@link RecipeCuts}). */
    static RecipeShares whole(double[] made, int[] chosen) {
        return new RecipeShares(made, chosen, true);
    }

    /** The items per process (a copy). */
    double[] made() {
        return made.clone();
    }

    /** The pattern per node (a copy). */
    int[] chosen() {
        return chosen.clone();
    }

    /** The last process of {@code node} with a share, else the one chosen for it. */
    int last(RecipeRun run, int node) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        for (int proc = nodes.procTo().getInt(node) - 1; proc >= nodes.procFrom().getInt(node); proc--) {
            if (run.candidate(proc) && made[proc] > 0) {
                return proc;
            }
        }
        return mine(run, node) ? chosen[node] : run.first(node);
    }

    /** Whether the pattern chosen for {@code node} is one of its own a pass may give demand to. */
    private boolean mine(RecipeRun run, int node) {
        int proc = chosen[node];
        return proc >= 0 && run.graph().procs().owner(proc) == node && run.candidate(proc);
    }

    /** {@code proc}'s share of {@code items}, rounded down; all of them where it made more than a double holds. */
    BigInteger items(RecipeRun run, int proc, BigInteger items) {
        double total = total(run, run.graph().procs().owner(proc));
        if (made[proc] <= 0 || total <= 0) {
            return BigInteger.ZERO;
        }
        if (whole) {
            return Double.isFinite(made[proc]) ? new BigDecimal(made[proc]).toBigInteger().min(items) : items;
        }
        return new BigDecimal(made[proc] / total).multiply(new BigDecimal(items)).toBigInteger();
    }

    private double total(RecipeRun run, int node) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        double total = 0;
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            total += run.candidate(proc) ? made[proc] : 0;
        }
        return total;
    }

    /** Per-process items and per-node patterns a repair changes ({@link RecipeRepair}). */
    record Pick(double[] made, int[] chosen) {
        /** Gives all of {@code node}'s demand to {@code proc}. */
        void give(RecipeRun run, int node, int proc) {
            RecipeGraph.Nodes nodes = run.graph().nodes();
            for (int other = nodes.procFrom().getInt(node); other < nodes.procTo().getInt(node); other++) {
                made[other] = other == proc ? 1 : 0;
            }
            chosen[node] = proc;
        }
    }
}
