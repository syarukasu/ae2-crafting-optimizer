package com.syaru.ae2craftingoptimizer.big;

/**
 * What crafts of a process need of a node below them, each key below crafted by its first usable process, no stock
 * counted ({@link #need}); the seed of a byproduct ({@link RecipeByproducts}) is what one craft of the giving process
 * needs of the gift's node, 0 when it needs none. A pass gives a gift that goes round only what the loop can take back
 * ({@link RecipePass}), so a catalyst, or a container that goes round, is in stock or crafted before the crafts that
 * give it back. The walks that fill the seeds are bounded in total ({@link #MAX_WORK}); past the bound a seed is the
 * largest long.
 */
final class RecipeSeeds {
    static final long MAX_WORK = 4_000_000L;
    private final RecipeGraph graph;
    private final long[] need;
    private long work;

    RecipeSeeds(RecipeGraph graph) {
        this.graph = graph;
        this.need = new long[graph.size()];
    }

    /** Sets the seed of every gift of {@code graph}. */
    static void fill(RecipeGraph graph) {
        RecipeSeeds seeds = new RecipeSeeds(graph);
        RecipeByproducts gifts = graph.gifts();
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
                gifts.seeds().set(gift, seeds.first(proc, gifts.target(gift)));
            }
        }
    }

    /** What one craft of {@code proc} needs of {@code target} below it. */
    private long first(int proc, int target) {
        return work > MAX_WORK ? Long.MAX_VALUE : need(proc, target, 1L);
    }

    /** What {@code crafts} crafts of {@code proc} need of {@code target} below them (saturated at the largest long). */
    long need(int proc, int target, long crafts) {
        java.util.Arrays.fill(need, 0L);
        request(proc, crafts);
        int[] order = graph.order();
        for (int position = graph.position()[graph.procs().owner(proc)] + 1; position < order.length; position++) {
            int node = order[position];
            work++;
            if (node != target && need[node] > 0) {
                expand(node);
            }
        }
        return need[target];
    }

    private void expand(int node) {
        int proc = RecipeChoice.first(graph, node);
        if (proc >= 0 && graph.nodes().kind(node) == RecipeNodes.CRAFT) {
            long made = graph.procs().made(proc);
            request(proc, need[node] / made + (need[node] % made == 0 ? 0 : 1));
        }
    }

    private void request(int proc, long crafts) {
        RecipeEdges edges = graph.edges();
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            if (edges.forward(edge)) {
                long items = times(times(crafts, edges.units(edge)), edges.template(edge));
                need[edges.target(edge)] = plus(need[edges.target(edge)], items);
            }
        }
    }

    private static long times(long a, long b) {
        long high = Math.multiplyHigh(a, b);
        return high != 0 || a * b < 0 ? Long.MAX_VALUE : a * b;
    }

    private static long plus(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }
}
