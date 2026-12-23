package com.syaru.ae2craftingoptimizer.big;

/**
 * The local move of an exact pass that ran a little short ({@link RecipeBorder}): a pattern that crafted from a key the
 * pass ran short of gives part of its items to another pattern of the same key that takes none of what ran short and
 * whose slots the stock left after the pass still covers, as many items as cover the shortage (with a margin and one
 * craft more, for the crafts' whole numbers), no more
 * than the stock left covers, and no more than the pattern made. What the moved items took of the first pattern's slots
 * is left again, and what they take of the second's no longer is, so later moves see the stock as it then stands.
 * Only slots of keys the stock holds count as covered (a key crafted here has nothing left), so a move never asks a key
 * below to craft more.
 */
final class RecipeMove {
    private static final double MARGIN = 1.125;
    private final RecipeRun run;
    private final double[] lack;
    private final double[] left;
    private final double[] items;
    private boolean moved;

    /** The moves of {@code pass}, counted as {@code scarcity} counts ({@link RecipeScarcity#count}). */
    RecipeMove(RecipeRun run, RecipePass pass, RecipeScarcity scarcity) {
        this.run = run;
        RecipeGraph graph = run.graph();
        this.lack = new double[graph.size()];
        this.left = new double[graph.size()];
        for (int node = 0; node < graph.size(); node++) {
            boolean counts = graph.nodes().kind(node) != RecipeGraph.Nodes.EMIT;
            lack[node] = counts ? scarcity.count(pass.table().get(RecipeTable.LACK, node)) * MARGIN : 0;
            left[node] = counts ? scarcity.count(pass.ledger().left(graph.nodes().key(node))) : 0;
        }
        this.items = new double[graph.procs().size()];
        for (int proc = 0; proc < items.length; proc++) {
            items[proc] = scarcity.count(pass.table().get(RecipeTable.CRAFTS, proc).multiply(graph.net(proc)));
        }
    }

    /** Whether any items moved. */
    boolean moved() {
        return moved;
    }

    /** The shares of the moves, from the pass's own crafts; {@code chosen} where a key crafted none. */
    RecipeShares shares(int[] chosen) {
        RecipeGraph.Procs procs = run.graph().procs();
        for (int proc = 0; proc < items.length; proc++) {
            if (items[proc] > 0 && run.chooses(procs.owner(proc))) {
                relieve(proc);
            }
        }
        return new RecipeShares(items, chosen);
    }

    /** Moves items off {@code proc} for each key it takes that ran short. */
    private void relieve(int proc) {
        RecipeGraph.Procs procs = run.graph().procs();
        for (int edge = procs.from(proc); edge < procs.to(proc) && items[proc] > 0; edge++) {
            int key = run.graph().edges().target(edge);
            double each = each(edge, proc);
            int other = each > 0 && lack[key] > 0 ? other(proc) : -1;
            if (other >= 0) {
                double wanted = Math.ceil(lack[key] / each) + run.graph().net(other).doubleValue();
                move(proc, other, Math.min(Math.min(items[proc], wanted), covered(other)));
            }
        }
    }

    /** The pattern of {@code proc}'s key that takes nothing short and whose slots the stock left covers most of. */
    private int other(int proc) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        int owner = run.graph().procs().owner(proc);
        int best = -1;
        double most = 0;
        for (int other = nodes.procFrom().getInt(owner); other < nodes.procTo().getInt(owner); other++) {
            double covered = other != proc && run.candidate(other) ? covered(other) : 0;
            best = covered > most ? other : best;
            most = Math.max(most, covered);
        }
        return best;
    }

    /**
     * The items of {@code proc}'s key the stock left covers the slots of, two crafts kept back for the crafts' whole
     * numbers (none where a slot takes a key short).
     */
    private double covered(int proc) {
        RecipeGraph.Procs procs = run.graph().procs();
        RecipeGraph.Edges edges = run.graph().edges();
        double covered = Double.POSITIVE_INFINITY;
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            double each = each(edge, proc);
            int key = edges.target(edge);
            covered = each > 0 ? Math.min(covered, lack[key] > 0 ? 0 : left[key] / each) : covered;
        }
        return covered == Double.POSITIVE_INFINITY ? 0 : Math.max(0, covered - 2 * run.graph().net(proc).doubleValue());
    }

    /** Moves {@code moved} items from {@code from} to {@code to}, their slots' stock with them. */
    private void move(int from, int to, double moved) {
        if (moved <= 0) {
            return;
        }
        this.moved = true;
        items[from] -= moved;
        items[to] += moved;
        take(from, -moved);
        take(to, moved);
    }

    /** What {@code moved} items of {@code proc} take of each slot's key: off its stock left, or off its shortage. */
    private void take(int proc, double moved) {
        RecipeGraph.Procs procs = run.graph().procs();
        RecipeGraph.Edges edges = run.graph().edges();
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            int key = edges.target(edge);
            double units = moved * each(edge, proc);
            if (units < 0 && lack[key] > 0) {
                double eased = Math.min(lack[key], -units);
                lack[key] -= eased;
                left[key] += eased + units;
            } else if (units != 0) {
                left[key] -= units;
            }
        }
    }

    /** What one item of {@code proc}'s key takes by forward slot {@code edge} of a key (else zero). */
    private double each(int edge, int proc) {
        RecipeGraph.Edges edges = run.graph().edges();
        boolean forward = edges.forward(edge) && edges.target(edge) >= 0;
        return forward ? (double) edges.units(edge) * edges.template(edge) / run.graph().net(proc).doubleValue() : 0;
    }
}
