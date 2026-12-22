package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * How a careful recipe pass shares a key's demand between its patterns that can run, in the service's order (their
 * priority): the first pattern that makes all of it with nothing new missing below it takes it all (as AE2 tries a
 * key's patterns), else each pattern but the last takes the most crafts it can make without anything new going missing
 * below it, found by probing ({@link RecipeProbe}: all of it first, else a gallop and a binary search), and the last
 * takes what is left. A probe follows only what its crafts change below the pattern, with the demand they add there
 * given to each key's first pattern, so a choice costs a logarithmic number of probes, never a walk per craft.
 */
final class RecipeChoice {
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
    static void split(RecipePass pass, int node, RecipeWant want) throws PlanCancelled {
        int whole = whole(pass, node, want);
        if (whole >= 0) {
            pass.allot(whole, want);
        } else {
            share(pass, node, want);
        }
    }

    /** The first process that makes all of {@code want} with nothing new missing below it, or -1. */
    private static int whole(RecipePass pass, int node, RecipeWant want) throws PlanCancelled {
        RecipeRun run = pass.run();
        RecipeNodes nodes = run.graph().nodes();
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            if (run.candidate(proc) && !pass.leavesShort(proc, pass.crafts(proc, want.items()), want, true)) {
                return proc;
            }
        }
        return -1;
    }

    /** Shares {@code want}'s items of {@code node} between the processes a pass may give demand to, in order. */
    private static void share(RecipePass pass, int node, RecipeWant want) throws PlanCancelled {
        RecipeRun run = pass.run();
        int last = last(run, node);
        RecipeWant open = want;
        for (int proc = first(run, node); proc != last && open.items().signum() > 0; proc++) {
            if (run.candidate(proc)) {
                open = part(pass, proc, open, open == want);
            }
        }
        if (open.items().signum() > 0) {
            pass.allot(last, open);
        }
    }

    /**
     * Gives {@code proc} the crafts it can make of {@code open}; what stays open. {@code whole}: the pass is as the check
     * of whole demands left it, which found all of {@code open} short by {@code proc}.
     */
    private static RecipeWant part(RecipePass pass, int proc, RecipeWant open, boolean whole) throws PlanCancelled {
        BigInteger net = pass.run().graph().net(proc);
        BigInteger crafts = feasible(new Probe(pass, proc, open), pass.crafts(proc, open.items()), whole);
        pass.apply(proc, crafts, open);
        return open.open(open.items().subtract(open.items().min(crafts.multiply(net))));
    }

    /**
     * The most crafts of the probe's process, of {@code most} that cover its demand, that leave nothing new missing below
     * it, exactly ({@code shortKnown}: all of them are known to leave something missing): all of them, else
     * none when one craft already leaves something new missing, else a gallop up from one craft and a binary search
     * between the last count that held and the first that did not, so the probes grow with the answer's bits.
     */
    private static BigInteger feasible(Probe probe, BigInteger most, boolean shortKnown) throws PlanCancelled {
        if (!shortKnown && probe.holds(most)) {
            return most;
        }
        BigInteger low = BigInteger.ZERO;
        BigInteger high = BigInteger.ONE;
        while (high.compareTo(most) < 0 && probe.holds(high)) {
            low = high;
            high = high.shiftLeft(1).min(most);
        }
        return search(probe, low, high);
    }

    /** The largest count from {@code low}, which holds, below {@code high}, which does not. */
    private static BigInteger search(Probe probe, BigInteger from, BigInteger to) throws PlanCancelled {
        BigInteger low = from;
        BigInteger high = to;
        while (high.subtract(low).compareTo(BigInteger.ONE) > 0) {
            BigInteger middle = low.add(high).shiftRight(1);
            if (probe.holds(middle)) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /** Probes of one process toward one demand. */
    private record Probe(RecipePass pass, int proc, RecipeWant open) {
        boolean holds(BigInteger crafts) throws PlanCancelled {
            return !pass.leavesShort(proc, crafts, open, false);
        }
    }
}
