package com.syaru.ae2craftingoptimizer.big;

/**
 * One plan of an amount in floating point ({@link RecipeMix}): walked down the visit order, each key takes what its
 * pool (byproducts given to it) and the stock hold and crafts the rest by the one pattern chosen for it, in whole
 * crafts, its slots then asking their keys (every forward slot, or the stock of a substitute that costs less). A slot that goes back to a key visited before it (round a cycle through other keys) can only
 * take that key's stock, and so can the first craft of a pattern that takes its own key back (its seed) and a slot
 * that takes a substitute. The plan's need of each key's own stock is a leaf's demand, and what back slots, seeds and
 * substitutes take of it. It costs
 * one walk of the chosen patterns' slots.
 */
final class RecipeFlow {
    private final RecipeRun run;
    private final double[] left;
    private final double[] net;
    private final double[] seed;
    private final RecipeSlots slots;

    RecipeFlow(RecipeRun run, double[] left, RecipeSlots slots) {
        this.run = run;
        this.left = left;
        this.slots = slots;
        this.net = new double[run.graph().procs().size()];
        this.seed = new double[net.length];
        for (int proc = 0; proc < net.length; proc++) {
            net[proc] = run.graph().net(proc).doubleValue();
            seed[proc] = run.graph().selfUse(proc).doubleValue();
        }
    }

    /**
     * A plan's demand of every key, what its back slots, seeds and substitutes need of the key's stock alone, and the
     * byproducts given to it.
     */
    record Need(double[] demand, double[] back, double[] pool) {
        Need(int size) {
            this(new double[size], new double[size], new double[size]);
        }

        /** What the plan needs of {@code node}'s stock alone: a leaf's demand, a key's back slots and seeds. */
        double alone(RecipeNodes nodes, int node) {
            return nodes.kind(node) == RecipeNodes.LEAF ? demand[node] + back[node] : back[node];
        }
    }

    /**
     * The plan of {@code want} by the patterns {@code prices} chose, each slot taking a substitute's stock where the
     * prices make it cheaper than its key; adds each process's items to {@code made}.
     */
    Need plan(RecipePrices prices, double want, double[] made) {
        int[] chosen = prices.chosen();
        RecipeGraph graph = run.graph();
        Need need = new Need(graph.size());
        need.demand()[0] = want;
        for (int node : graph.order()) {
            double rest = need.demand()[node] - need.pool()[node] - left[node];
            int proc = chosen[node];
            if (rest > 0 && proc >= 0 && graph.nodes().kind(node) == RecipeNodes.CRAFT) {
                made[proc] += rest;
                need.back()[node] += seed[proc];
                double crafts = Math.ceil(rest / net[proc]);
                ask(proc, crafts, need, prices);
                give(proc, crafts, need);
            }
        }
        return need;
    }

    private void ask(int proc, double crafts, Need need, RecipePrices prices) {
        RecipeGraph graph = run.graph();
        RecipeEdges edges = graph.edges();
        int owner = graph.procs().owner(proc);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            int target = edges.target(edge);
            double units = crafts * edges.units(edge) * edges.template(edge);
            if (target >= 0 && edges.forward(edge)) {
                forward(edge, units, need, prices);
            } else if (target >= 0 && target != owner) {
                need.back()[target] += units;
            }
        }
    }

    /** {@code units} of forward slot {@code edge}: a cheaper substitute's stock, else its key. */
    private void forward(int edge, double units, Need need, RecipePrices prices) {
        int target = run.graph().edges().target(edge);
        int other = slots.substitute(edge, prices.values(), prices.stocked());
        if (other >= 0) {
            need.back()[other] += units;
        } else {
            need.demand()[target] += units;
        }
    }

    private void give(int proc, double crafts, Need need) {
        RecipeGraph graph = run.graph();
        RecipeByproducts gifts = graph.gifts();
        int owner = graph.position()[graph.procs().owner(proc)];
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            if (graph.position()[gifts.target(gift)] > owner) {
                need.pool()[gifts.target(gift)] += crafts * gifts.amount(gift);
            }
        }
    }
}
