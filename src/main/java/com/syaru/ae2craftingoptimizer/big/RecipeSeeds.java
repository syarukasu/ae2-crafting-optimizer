package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * What crafts of a process need of a node below them, at most ({@link #need}): each key below asked of every usable
 * process of it as if that one made all of it (whichever a pass chooses), and of every process below that gives it as a
 * byproduct as if that one gave all of it, no stock counted. The seed of a byproduct
 * ({@link RecipeByproducts}) is what one craft of the giving process needs of the gift's node so, 0 when no choice
 * below needs it. A pass gives a gift that goes round only what the loop can take back
 * * ({@link RecipeSupply}), so a catalyst, or a container that goes round, is in stock or crafted before the crafts that
 * give it back. The walks that fill the seeds are bounded in total ({@link #MAX_WORK}); past the bound a seed is the
 * largest long.
 */
final class RecipeSeeds {
    static final long MAX_WORK = 4_000_000L;
    private final RecipeGraph graph;
    private final long[] need;
    private final IntArrayList[] givers;
    private int origin;
    private long work;

    RecipeSeeds(RecipeGraph graph) {
        this.graph = graph;
        this.need = new long[graph.size()];
        this.givers = givers(graph);
    }

    /** The gifts that reach each node. */
    private static IntArrayList[] givers(RecipeGraph graph) {
        IntArrayList[] givers = new IntArrayList[graph.size()];
        RecipeByproducts gifts = graph.gifts();
        for (int gift = 0; gift < gifts.targets().size(); gift++) {
            int target = gifts.target(gift);
            if (givers[target] == null) {
                givers[target] = new IntArrayList();
            }
            givers[target].add(gift);
        }
        return givers;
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
        origin = proc;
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

    /**
     * Requests what each usable process of {@code node} would take to make all of its need alone, and what each process
     * below that gives {@code node} as a byproduct would take to give it all.
     */
    private void expand(int node) {
        given(node);
        if (graph.nodes().kind(node) != RecipeNodes.CRAFT) {
            return;
        }
        RecipeNodes nodes = graph.nodes();
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            if (graph.procs().usable(proc)) {
                request(proc, crafts(need[node], graph.net(proc)));
            }
        }
    }

    private void given(int node) {
        IntArrayList gifts = givers[node];
        for (int i = 0; gifts != null && i < gifts.size(); i++) {
            int giver = giverOf(gifts.getInt(i));
            long amount = graph.gifts().amount(gifts.getInt(i));
            if (below(giver) && amount > 0) {
                request(giver, crafts(need[node], amount));
            }
        }
    }

    /** Whether {@code giver} is another process than the walk's, below it. */
    private boolean below(int giver) {
        RecipeProcs procs = graph.procs();
        return giver != origin && graph.position()[procs.owner(giver)] > graph.position()[procs.owner(origin)];
    }

    private static long crafts(long items, long each) {
        return items / each + (items % each == 0 ? 0 : 1);
    }

    /** The process that gives {@code gift}. */
    private int giverOf(int gift) {
        RecipeByproducts gifts = graph.gifts();
        int low = 0;
        int high = graph.procs().size() - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (gifts.from(middle) <= gift) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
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
