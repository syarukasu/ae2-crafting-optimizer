package com.syaru.ae2craftingoptimizer.big;

/**
 * The one-pass repair of an exact pass that ran short ({@link RecipeMix}): every key it ran short of weighs one per
 * item of its stock, every key is priced by its cheapest pattern at those weights (walked up), and each key with a
 * choice that crafted in the pass gives its crafts to the pattern whose whole crafts, as many as cover what the key
 * crafted, take the least of the keys it ran short of (in whole crafts, slots counted before any byproduct comes back,
 * so a small amount takes the pattern whose one craft fits). A key whose patterns all take none keeps its shares.
 */
final class RecipeRepair {
    private final RecipeRun run;
    private final RecipeScarcity scarcity;

    RecipeRepair(RecipeRun run, RecipeScarcity scarcity) {
        this.run = run;
        this.scarcity = scarcity;
    }

    /** The shares of the repair of {@code pass}, which planned by {@code made} (items per process) and {@code chosen}. */
    RecipeShares shares(RecipePass pass, double[] made, int[] chosen) {
        RecipeGraph graph = run.graph();
        double[] cost = new double[graph.size()];
        RecipeShares.Pick pick = new RecipeShares.Pick(made.clone(), chosen.clone());
        int[] order = graph.order();
        for (int at = order.length - 1; at >= 0; at--) {
            int node = order[at];
            boolean lacking = graph.nodes().kind(node) != RecipeGraph.Nodes.EMIT
                    && pass.table().get(RecipeTable.LACK, node).signum() > 0;
            cost[node] = (lacking ? scarcity.unit(node) : 0) + least(node, cost);
            if (run.chooses(node)) {
                repick(pass, node, cost, pick);
            }
        }
        return new RecipeShares(pick.made(), pick.chosen());
    }

    /** The least a usable pattern of {@code node} costs per item at {@code cost} (none: zero). */
    private double least(int node, double[] cost) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        double least = Double.POSITIVE_INFINITY;
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            least = run.graph().procs().usable(proc) ? Math.min(least, craft(proc, cost) / net(proc)) : least;
        }
        return least == Double.POSITIVE_INFINITY ? 0 : least;
    }

    /** What one craft of {@code proc} takes at {@code cost}, every forward slot, no byproduct taken off. */
    private double craft(int proc, double[] cost) {
        RecipeGraph graph = run.graph();
        RecipeGraph.Edges edges = graph.edges();
        double craft = 0;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            boolean forward = edges.forward(edge) && edges.target(edge) >= 0;
            craft += forward ? (double) edges.units(edge) * edges.template(edge) * cost[edges.target(edge)] : 0;
        }
        return craft;
    }

    private double net(int proc) {
        return run.graph().net(proc).doubleValue();
    }

    /**
     * Gives all of {@code node}'s crafted items to the pattern whose whole crafts covering them cost least at
     * {@code cost}, where any costs anything.
     */
    private void repick(RecipePass pass, int node, double[] cost, RecipeShares.Pick pick) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        double items = items(pass, node);
        int best = -1;
        double least = Double.POSITIVE_INFINITY;
        double most = 0;
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            double whole = whole(proc, items, cost);
            best = whole < least ? proc : best;
            least = Math.min(least, whole);
            most = whole == Double.POSITIVE_INFINITY ? most : Math.max(most, whole);
        }
        if (items > 0 && most > 0) {
            pick.give(run, node, best);
        }
    }

    /** What {@code node}'s processes crafted in {@code pass}, net items of its key. */
    private double items(RecipePass pass, int node) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        double items = 0;
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            items += scarcity.count(pass.table().get(RecipeTable.CRAFTS, proc).multiply(run.graph().net(proc)));
        }
        return items;
    }

    /** What the whole crafts of {@code proc} that cover {@code items} take at {@code cost} (infinite: not a candidate). */
    private double whole(int proc, double items, double[] cost) {
        return run.candidate(proc) ? Math.ceil(items / net(proc)) * craft(proc, cost) : Double.POSITIVE_INFINITY;
    }
}
