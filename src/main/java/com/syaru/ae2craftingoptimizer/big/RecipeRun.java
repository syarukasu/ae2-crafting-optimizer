package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.BitSet;

/**
 * What every pass of one recipe plan shares: the graph, the node-visit budget, the nodes below each process a choice
 * between patterns probes ({@link RecipeChoice}), walked once per process, and the needs of loops ({@link RecipeSeeds}).
 */
final class RecipeRun {
    private final RecipeGraph graph;
    private final RecipeBudget budget;
    private final RecipeReach reach;
    private final RecipeSeeds seeds;
    private final Int2ObjectOpenHashMap<BitSet> below = new Int2ObjectOpenHashMap<>();

    RecipeRun(RecipeGraph graph, RecipeBudget budget) {
        this.graph = graph;
        this.budget = budget;
        this.reach = new RecipeReach(graph.nodes(), graph.procs(), graph.edges());
        this.seeds = new RecipeSeeds(graph);
    }

    /** What crafts of a process need of a node below them ({@link RecipeSeeds#need}). */
    RecipeSeeds seeds() {
        return seeds;
    }

    RecipeGraph graph() {
        return graph;
    }

    void step() throws TooComplex {
        budget.step();
    }

    /** The nodes reachable below {@code proc}. */
    BitSet below(int proc) {
        BitSet nodes = below.get(proc);
        if (nodes == null) {
            nodes = reach.reachable(proc);
            below.put(proc, nodes);
        }
        return nodes;
    }
}
