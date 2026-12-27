package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.PriorityQueue;

/**
 * The order a recipe pass visits nodes in: every node after all the processes that may request it (so its demand is
 * whole when it is visited), and, where no cycle forbids it, after the first usable process of every key that gives it
 * a byproduct (so the byproduct is there when it is needed). A key's later patterns hold nothing back: a pattern that
 * makes a key as a byproduct of another is that other key's pattern too (AE2 lists it for both), so their waits would
 * go round between the two keys. Among the nodes ready at once, the
 * walk's own order (reverse postorder, close to AE2's depth-first order) decides. Where only byproducts hold every node
 * back (they go round), the first in the walk's order whose requesters are all visited goes on, and the byproducts it
 * waited for go to its pool when they come. Every pick costs a logarithm of the graph, never a walk of it.
 */
final class RecipeOrder {
    private final RecipeGraph.Nodes nodes;
    private final RecipeGraph.Procs procs;
    private final RecipeGraph.Edges edges;
    private final RecipeByproducts gifts;
    private final int[] requests;
    private final int[] waits;

    private RecipeOrder(RecipeGraph.Nodes nodes, RecipeGraph.Procs procs, RecipeGraph.Edges edges,
            RecipeByproducts gifts) {
        this.nodes = nodes;
        this.procs = procs;
        this.edges = edges;
        this.gifts = gifts;
        this.requests = new int[nodes.size()];
        this.waits = new int[nodes.size()];
    }

    /** The visit order of {@code graph}'s nodes ({@code order} and {@code position} not read), ranks from the walk. */
    static int[] of(RecipeGraph graph, IntArrayList postorder) {
        return of(graph, ranks(postorder, graph.size()));
    }

    /** The visit order of {@code graph}'s nodes, of those ready at once the one of the least {@code rank} first. */
    static int[] of(RecipeGraph graph, int[] rank) {
        RecipeOrder order = new RecipeOrder(graph.nodes(), graph.procs(), graph.edges(), graph.gifts());
        order.count();
        return order.sort(rank);
    }

    /** The position of each node in {@code order}. */
    static int[] positions(int[] order) {
        int[] position = new int[order.length];
        for (int i = 0; i < order.length; i++) {
            position[order[i]] = i;
        }
        return position;
    }

    private static int[] ranks(IntArrayList postorder, int size) {
        int[] rank = new int[size];
        for (int i = 0; i < postorder.size(); i++) {
            rank[postorder.getInt(i)] = size - 1 - i;
        }
        return rank;
    }

    private void count() {
        for (int proc = 0; proc < procs.size(); proc++) {
            countProc(proc, 1, null);
        }
    }

    /** Adds {@code step} to the counts of every node {@code proc} requests or gives to; offers those now ready. */
    private void countProc(int proc, int step, Ready ready) {
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            if (edges.forward(edge)) {
                requests[edges.target(edge)] += step;
                offer(ready, edges.target(edge));
            }
        }
        int owner = procs.owner(proc);
        for (int gift = gifts.from(proc); gift < gifts.to(proc) && primary(owner, proc); gift++) {
            if (gifts.target(gift) != owner) {
                waits[gifts.target(gift)] += step;
                offer(ready, gifts.target(gift));
            }
        }
    }

    private int[] sort(int[] rank) {
        Ready ready = new Ready(new PriorityQueue<>((a, b) -> Integer.compare(rank[a], rank[b])),
                new PriorityQueue<>((a, b) -> Integer.compare(rank[a], rank[b])), new boolean[rank.length]);
        for (int node = 0; node < rank.length; node++) {
            offer(ready, node);
        }
        int[] order = new int[rank.length];
        for (int next = 0; next < order.length; next++) {
            int node = ready.whole().isEmpty() ? forced(ready) : ready.whole().poll();
            ready.done()[node] = true;
            order[next] = node;
            release(ready, node);
        }
        return order;
    }

    /** Whether {@code proc} is the first usable process of {@code owner} (the one a greedy pass crafts by). */
    private boolean primary(int owner, int proc) {
        int first = nodes.procFrom().getInt(owner);
        while (first < proc && !procs.usable(first)) {
            first++;
        }
        return first == proc && procs.usable(proc);
    }

    private void offer(Ready ready, int node) {
        if (ready != null && requests[node] == 0) {
            ready.free().add(node);
            if (waits[node] == 0) {
                ready.whole().add(node);
            }
        }
    }

    /** The first node in the walk's order whose requesters are all visited; its byproduct waits are dropped. */
    private int forced(Ready ready) {
        while (ready.done()[ready.free().peek()]) {
            ready.free().poll();
        }
        int best = ready.free().poll();
        waits[best] = Integer.MIN_VALUE / 2;
        return best;
    }

    private void release(Ready ready, int node) {
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            countProc(proc, -1, ready);
        }
    }

    /**
     * The nodes ready to visit: those nothing holds back ({@code whole}), those whose requesters are all visited
     * ({@code free}, the forced picks), each by the walk's order, and the nodes visited.
     */
    private record Ready(PriorityQueue<Integer> whole, PriorityQueue<Integer> free, boolean[] done) {
    }
}
