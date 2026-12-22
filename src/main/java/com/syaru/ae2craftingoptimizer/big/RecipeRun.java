package com.syaru.ae2craftingoptimizer.big;

import java.util.BitSet;

/**
 * What every pass of one recipe plan shares: the graph, the planner
 * policies' sessions (contract 4), the processes that can run on the stock ({@link RecipeViable}) and the needs of
 * loops ({@link RecipeSeeds}).
 */
final class RecipeRun {
    private final RecipeGraph graph;
    private final PolicySessions policies;
    private final RecipeSeeds seeds;
    private final BitSet running;

    RecipeRun(RecipeGraph graph, PolicySessions policies, BitSet running) {
        this.graph = graph;
        this.policies = policies;
        this.seeds = new RecipeSeeds(graph);
        this.running = running;
    }

    /**
     * Whether a careful pass has a choice to make at {@code node}: two of its processes or more can run on the stock
     * (where none can, whichever a pass picks goes missing, so it picks the first).
     */
    boolean chooses(int node) {
        int from = graph.nodes().procFrom().getInt(node);
        int to = graph.nodes().procTo().getInt(node);
        int first = running.nextSetBit(from);
        return first >= 0 && first < to && running.nextSetBit(first + 1) >= 0 && running.nextSetBit(first + 1) < to;
    }

    /**
     * Whether a pass may give demand to {@code proc}: a usable process that can run on the stock
     * ({@link RecipeViable}), or any usable process of a key none of whose processes can run.
     */
    boolean candidate(int proc) {
        if (!graph.procs().usable(proc)) {
            return false;
        }
        if (running.get(proc)) {
            return true;
        }
        int owner = graph.procs().owner(proc);
        int next = running.nextSetBit(graph.nodes().procFrom().getInt(owner));
        return next < 0 || next >= graph.nodes().procTo().getInt(owner);
    }

    /** What crafts of a process need of a node below them ({@link RecipeSeeds#need}). */
    RecipeSeeds seeds() {
        return seeds;
    }

    RecipeGraph graph() {
        return graph;
    }

    PolicySessions policies() {
        return policies;
    }

    void step() throws PlanCancelled {
        Guard.check();
    }
}
