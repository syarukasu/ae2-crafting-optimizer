package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.BitSet;

/**
 * What every pass of one recipe plan shares: the graph, the plan's bound and cancel check ({@link Guard}), the planner
 * policies' sessions (contract 4), the processes that can run on the stock ({@link RecipeViable}), the nodes below each
 * process a choice between patterns probes ({@link RecipeChoice}), walked once per process, and the needs of loops
 * ({@link RecipeSeeds}).
 */
final class RecipeRun {
    /**
     * Node visits of a plan past which a careful pass stops choosing and gives each key to its first pattern that can
     * run, as a greedy pass does: probes cost a walk below the pattern each, so a plan short of stock all over a large
     * graph ends in bounded time, showing what goes missing, rather than probing every key.
     */
    static final long CAREFUL_STEPS = 1_000_000L;
    private final RecipeGraph graph;
    private final Guard guard;
    private final PolicySessions policies;
    private final RecipeSeeds seeds;
    private final BitSet running;
    private final Int2ObjectOpenHashMap<BitSet> below = new Int2ObjectOpenHashMap<>();

    RecipeRun(RecipeGraph graph, Guard guard, PolicySessions policies, BitSet running) {
        this.graph = graph;
        this.guard = guard;
        this.policies = policies;
        this.seeds = new RecipeSeeds(graph);
        this.running = running;
    }

    /**
     * Whether a careful pass has a choice to make at {@code node}: two of its processes or more can run on the stock
     * (where none can, whichever a pass picks goes missing, so it picks the first), within {@link #CAREFUL_STEPS}.
     */
    boolean chooses(int node) {
        if (guard.steps() > CAREFUL_STEPS) {
            return false;
        }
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

    void step() throws TooComplex {
        guard.step();
    }

    /** Counts a probe's copy of the pass's tables: one visit per 8 nodes of the graph. */
    void fork() throws TooComplex {
        guard.step(1 + graph.size() / 8);
    }

    /** The nodes reachable below {@code proc}. */
    BitSet below(int proc) {
        BitSet nodes = below.get(proc);
        if (nodes == null) {
            nodes = new RecipeReach(graph.nodes(), graph.procs(), graph.edges()).reachable(proc);
            below.put(proc, nodes);
        }
        return nodes;
    }
}
