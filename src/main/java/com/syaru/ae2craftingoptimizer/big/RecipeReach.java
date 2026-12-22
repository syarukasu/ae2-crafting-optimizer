package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.BitSet;

/**
 * Which nodes a process needs below it: the nodes reachable from its slots over forward slots of usable processes (the
 * nodes a choice between patterns probes, {@link RecipeChoice}).
 */
final class RecipeReach {
    private final RecipeNodes nodes;
    private final RecipeProcs procs;
    private final RecipeEdges edges;

    RecipeReach(RecipeNodes nodes, RecipeProcs procs, RecipeEdges edges) {
        this.nodes = nodes;
        this.procs = procs;
        this.edges = edges;
    }

    /** Every node reachable below {@code proc}. */
    BitSet reachable(int proc) {
        BitSet seen = new BitSet(nodes.size());
        IntArrayList queue = new IntArrayList();
        enqueue(proc, seen, queue);
        while (!queue.isEmpty()) {
            int node = queue.popInt();
            for (int next = nodes.procFrom().getInt(node); next < nodes.procTo().getInt(node); next++) {
                if (procs.usable(next)) {
                    enqueue(next, seen, queue);
                }
            }
        }
        return seen;
    }

    private void enqueue(int proc, BitSet seen, IntArrayList queue) {
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            int target = edges.target(edge);
            if (edges.forward(edge) && target >= 0 && !seen.get(target)) {
                seen.set(target);
                queue.add(target);
            }
        }
    }
}
