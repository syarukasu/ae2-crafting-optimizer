package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * How a careful recipe pass shares a key's demand between its usable patterns, in the service's order, as AE2's tree
 * tries them: each pattern but the last takes the most crafts it can make without anything new going missing below it,
 * found by probing ({@link RecipePass#probe}: all of it first, else a binary search), and the last takes what is left.
 * A probe visits only the nodes below the pattern, with the keys there given to their first pattern, so a choice costs
 * a logarithmic number of sub-passes, never a tree walk per craft.
 */
final class RecipeChoice {
    private RecipeChoice() {
    }

    /** The first usable process of {@code node}. */
    static int first(RecipeGraph graph, int node) {
        RecipeProcs procs = graph.procs();
        for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
            if (procs.usable(proc)) {
                return proc;
            }
        }
        return -1;
    }

    private static int last(RecipeGraph graph, int node) {
        RecipeProcs procs = graph.procs();
        for (int proc = graph.nodes().procTo().getInt(node) - 1; proc >= graph.nodes().procFrom().getInt(node); proc--) {
            if (procs.usable(proc)) {
                return proc;
            }
        }
        return -1;
    }

    /** Shares {@code need} items of {@code node} between its usable processes. */
    static void split(RecipePass pass, int node, BigInteger need) throws TooComplex {
        RecipeGraph graph = pass.run().graph();
        int last = last(graph, node);
        BigInteger open = need;
        for (int proc = first(graph, node); proc != last && open.signum() > 0; proc++) {
            if (graph.procs().usable(proc)) {
                open = share(pass, proc, open);
            }
        }
        if (open.signum() > 0) {
            pass.allot(last, open);
        }
    }

    /** Gives {@code proc} the crafts it can make of {@code open}; what stays open. */
    private static BigInteger share(RecipePass pass, int proc, BigInteger open) throws TooComplex {
        BigInteger made = BigInteger.valueOf(pass.run().graph().procs().made(proc));
        BigInteger crafts = feasible(pass, proc, VmTable.ceilDiv(open, made));
        pass.apply(proc, crafts);
        return open.subtract(open.min(crafts.multiply(made)));
    }

    /** The most crafts up to {@code most} that leave nothing new missing below {@code proc}. */
    private static BigInteger feasible(RecipePass pass, int proc, BigInteger most) throws TooComplex {
        BigInteger base = pass.probe(proc, BigInteger.ZERO);
        if (pass.probe(proc, most).compareTo(base) <= 0) {
            return most;
        }
        BigInteger low = BigInteger.ZERO;
        BigInteger high = most;
        while (high.subtract(low).compareTo(BigInteger.ONE) > 0) {
            BigInteger middle = low.add(high).shiftRight(1);
            if (pass.probe(proc, middle).compareTo(base) <= 0) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }
}
