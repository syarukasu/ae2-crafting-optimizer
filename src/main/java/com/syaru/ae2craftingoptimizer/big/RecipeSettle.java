package com.syaru.ae2craftingoptimizer.big;

/**
 * The exact pass of a mix near the border ({@link RecipeBorder}): the pass of its shares where nothing goes missing,
 * else of its local moves ({@link RecipeMove}), each from the pass before, while one in {@value #PATIENCE} runs short of
 * less than any before (by 1/64, or one item); or none.
 */
final class RecipeSettle {
    private static final int PATIENCE = 3;
    private static final double MOVE = 1.0 / 64;
    private final RecipeRun run;
    private final RecipeScarcity scarcity;
    private final Exact exact;
    private double lack;
    private int since;

    /** Tries shares exactly: the pass, whatever goes missing. */
    interface Exact {
        RecipePass plan(RecipeShares shares) throws PlanCancelled;
    }

    RecipeSettle(RecipeRun run, RecipeScarcity scarcity, Exact exact) {
        this.run = run;
        this.scarcity = scarcity;
        this.exact = exact;
    }

    /** The pass of {@code shares} or of their moves where nothing goes missing, else null. */
    RecipePass pass(RecipeShares shares) throws PlanCancelled {
        RecipePass pass = exact.plan(shares);
        lack = Double.POSITIVE_INFINITY;
        since = 0;
        closer(pass);
        while (going(pass)) {
            RecipePass next = moved(pass, shares.chosen());
            if (next == null) {
                return null;
            }
            pass = next;
            since = closer(pass) ? 0 : since + 1;
        }
        return pass.missing() ? null : pass;
    }

    /** Whether {@code pass} is moved again: it runs short, and one of the last {@value #PATIENCE} ran short of less. */
    private boolean going(RecipePass pass) {
        return pass.missing() && since < PATIENCE;
    }

    /** The exact pass of the local moves of {@code pass}, or null where nothing moved. */
    private RecipePass moved(RecipePass pass, int[] chosen) throws PlanCancelled {
        RecipeMove move = new RecipeMove(run, pass, scarcity);
        RecipeShares next = move.shares(chosen);
        return move.moved() ? exact.plan(next) : null;
    }

    /** Whether {@code pass} runs short of less than any pass before (by 1/64, or one item). */
    private boolean closer(RecipePass pass) {
        double lacking = 0;
        for (int node = 0; node < run.graph().size(); node++) {
            lacking += run.graph().nodes().kind(node) == RecipeGraph.Nodes.EMIT ? 0
                    : scarcity.count(pass.table().get(RecipeTable.LACK, node));
        }
        boolean closer = lacking < lack;
        lack = closer ? lacking - Math.max(1, lacking * MOVE) : lack;
        return closer;
    }
}
