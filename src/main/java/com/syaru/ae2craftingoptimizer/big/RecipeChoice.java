package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * How a careful recipe pass shares a key's demand between its patterns that can run, in the service's order (their
 * priority): the first pattern that makes all of it with nothing new missing below it takes it all (as AE2 tries a
 * key's patterns), else each pattern but the last takes the most crafts it can make without anything new going missing
 * below it, found by probing ({@link RecipePass#probe}: all of it first, else a binary search), and the last takes what
 * is left.
 * A probe visits only the nodes below the pattern, with the keys there given to their first pattern, so a choice costs
 * a logarithmic number of sub-passes, never a walk per craft.
 */
final class RecipeChoice {
    /** The bits of a pattern's crafts a binary search finds; past them it stops short by less than one part in 2^62. */
    private static final int SEARCH_BITS = 62;

    private RecipeChoice() {
    }

    /** The first process of {@code node} a pass may give demand to ({@link RecipeRun#candidate}). */
    static int first(RecipeRun run, int node) {
        RecipeNodes nodes = run.graph().nodes();
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            if (run.candidate(proc)) {
                return proc;
            }
        }
        return -1;
    }

    private static int last(RecipeRun run, int node) {
        RecipeNodes nodes = run.graph().nodes();
        for (int proc = nodes.procTo().getInt(node) - 1; proc >= nodes.procFrom().getInt(node); proc--) {
            if (run.candidate(proc)) {
                return proc;
            }
        }
        return -1;
    }

    /**
     * Gives {@code want}'s items of {@code node} to the first process that makes them all without anything new going
     * missing below it, else shares them between the processes a pass may give demand to.
     */
    static void split(RecipePass pass, int node, RecipeWant want) throws TooComplex {
        int whole = whole(pass, node, want);
        if (whole >= 0) {
            pass.allot(whole, want);
        } else {
            share(pass, node, want);
        }
    }

    /** The first process that makes all of {@code want} with nothing new missing below it, or -1. */
    private static int whole(RecipePass pass, int node, RecipeWant want) throws TooComplex {
        RecipeRun run = pass.run();
        RecipeNodes nodes = run.graph().nodes();
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            if (run.candidate(proc) && pass.probe(proc, pass.crafts(proc, want.items()), want)
                    .compareTo(pass.probe(proc, BigInteger.ZERO, want)) <= 0) {
                return proc;
            }
        }
        return -1;
    }

    /** Shares {@code want}'s items of {@code node} between the processes a pass may give demand to, in order. */
    private static void share(RecipePass pass, int node, RecipeWant want) throws TooComplex {
        RecipeRun run = pass.run();
        int last = last(run, node);
        RecipeWant open = want;
        for (int proc = first(run, node); proc != last && open.items().signum() > 0; proc++) {
            if (run.candidate(proc)) {
                open = part(pass, proc, open);
            }
        }
        if (open.items().signum() > 0) {
            pass.allot(last, open);
        }
    }

    /** Gives {@code proc} the crafts it can make of {@code open}; what stays open. */
    private static RecipeWant part(RecipePass pass, int proc, RecipeWant open) throws TooComplex {
        BigInteger net = BigInteger.valueOf(pass.run().graph().net(proc));
        BigInteger crafts = feasible(pass, proc, open);
        pass.apply(proc, crafts, open);
        return open.open(open.items().subtract(open.items().min(crafts.multiply(net))));
    }

    /**
     * The most crafts toward {@code open} that leave nothing new missing below {@code proc}, found to within
     * {@code most >> SEARCH_BITS} crafts (at most that many fewer), so a search over amounts beyond a long takes as many
     * probes as one within it.
     */
    private static BigInteger feasible(RecipePass pass, int proc, RecipeWant open) throws TooComplex {
        BigInteger most = pass.crafts(proc, open.items());
        BigInteger base = pass.probe(proc, BigInteger.ZERO, open);
        if (pass.probe(proc, most, open).compareTo(base) <= 0) {
            return most;
        }
        BigInteger low = BigInteger.ZERO;
        BigInteger high = most;
        BigInteger step = most.shiftRight(SEARCH_BITS).max(BigInteger.ONE);
        while (high.subtract(low).compareTo(step) > 0) {
            BigInteger middle = low.add(high).shiftRight(1);
            if (pass.probe(proc, middle, open).compareTo(base) <= 0) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }
}
