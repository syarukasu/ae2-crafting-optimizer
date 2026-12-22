package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * How a pass gives a key's demand to its patterns that can run, in the service's order (their priority): all to the
 * first, or, in a pass with shares ({@link RecipeShares}), to each pattern but the last that takes a share the crafts
 * that make its share, and the rest to the last pattern that takes one.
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

    /** Shares {@code want}'s items of {@code node} between its processes as {@code shares} say. */
    static void split(RecipePass pass, int node, RecipeWant want, RecipeShares shares) {
        RecipeRun run = pass.run();
        RecipeNodes nodes = run.graph().nodes();
        int last = shares.last(run, node);
        RecipeWant open = want;
        for (int proc = nodes.procFrom().getInt(node); proc < last && open.items().signum() > 0; proc++) {
            if (run.candidate(proc)) {
                open = part(pass, proc, open, shares.items(run, proc, want.items()));
            }
        }
        if (open.items().signum() > 0) {
            pass.allot(last, open);
        }
    }

    /** Gives {@code proc} the crafts that make {@code items} of {@code open} (at most all of it); what stays open. */
    private static RecipeWant part(RecipePass pass, int proc, RecipeWant open, BigInteger items) {
        BigInteger crafts = pass.crafts(proc, items.min(open.items()));
        pass.apply(proc, crafts, open);
        BigInteger made = crafts.multiply(pass.run().graph().net(proc));
        return open.open(open.items().subtract(open.items().min(made)));
    }
}
