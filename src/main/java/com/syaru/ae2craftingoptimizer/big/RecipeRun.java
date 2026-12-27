package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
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
    /** Per slot: 0 not read yet, 1 the stock holds no substitute of it, 2 it does ({@link #plain}). */
    private final byte[] slots;
    private final Trials trials = new Trials();

    RecipeRun(RecipeGraph graph, PolicySessions policies, BitSet running) {
        this.graph = graph;
        this.policies = policies;
        this.seeds = new RecipeSeeds(graph);
        this.running = running;
        this.slots = new byte[graph.edges().size()];
    }

    /**
     * Whether the stock holds no key a slot takes besides its node's key (no possible input's family holds another key
     * the slot accepts), read once per slot: such a slot asks its node all its units, in any order of the job's.
     */
    boolean plain(int edge, RecipeLedger ledger) {
        if (slots[edge] == 0) {
            slots[edge] = substitutes(edge, ledger) ? (byte) 2 : (byte) 1;
        }
        return slots[edge] == 1;
    }

    private boolean substitutes(int edge, RecipeLedger ledger) {
        AEKey node = graph.nodes().key(graph.edges().target(edge));
        IPatternDetails.IInput input = graph.edges().input(edge);
        for (GenericStack stack : input.getPossibleInputs()) {
            for (AEKey key : ledger.family(stack.what())) {
                if (!key.equals(node) && ledger.valid(input, key)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether a pass with shares has a choice to make at {@code node}: two of its processes or more can run on the stock
     * (where none can, whichever a pass picks goes missing, so it picks the first).
     */
    boolean chooses(int node) {
        int from = graph.nodes().procFrom().getInt(node);
        int to = graph.nodes().procTo().getInt(node);
        int first = running.nextSetBit(from);
        return first >= 0 && first < to && running.nextSetBit(first + 1) >= 0 && running.nextSetBit(first + 1) < to;
    }

    /**
     * Whether a pass may give demand to {@code proc}: a usable process not dropped ({@link Trials}) that can run on
     * the stock ({@link RecipeViable}), or any such process of a key none of whose other such processes can run.
     */
    boolean candidate(int proc) {
        if (!graph.procs().usable(proc) || trials.dropped(proc)) {
            return false;
        }
        if (running.get(proc)) {
            return true;
        }
        int owner = graph.procs().owner(proc);
        int next = nextRunning(graph.nodes().procFrom().getInt(owner));
        return next < 0 || next >= graph.nodes().procTo().getInt(owner);
    }

    /** The first process of {@code node} a pass may give demand to ({@link #candidate}), or -1. */
    int first(int node) {
        for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
            if (candidate(proc)) {
                return proc;
            }
        }
        return -1;
    }

    /** The first process from {@code from} on that can run on the stock and is not dropped, or -1. */
    private int nextRunning(int from) {
        int next = running.nextSetBit(from);
        while (next >= 0 && trials.dropped(next)) {
            next = running.nextSetBit(next + 1);
        }
        return next;
    }

    /** Whether passes may not count on loop gift {@code gift} ({@link RecipeLoops}). */
    boolean banned(int gift) {
        return trials.banned(gift);
    }

    /** How the plan is made again ({@link RecipeVm}). */
    Trials trials() {
        return trials;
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
        PlanCancelled.check();
    }

    /**
     * How a plan is made again after a pass that cannot be run or falls short ({@link RecipeVm}): the loop gifts a pass
     * may not count on ({@link RecipeLoops}), the order's patterns a pass may not give demand to (AE2 tries an order's
     * patterns in turn and drops one that cannot make it), and whether a pass counts a key's loops before its stock.
     */
    static final class Trials {
        private final BitSet banned = new BitSet();
        private final BitSet dropped = new BitSet();
        private boolean loopFirst;
        private boolean ruled;

        /** Whether passes may not count on loop gift {@code gift}. */
        boolean banned(int gift) {
            return banned.get(gift);
        }

        /** Bans the loop gifts in {@code gifts}; whether any was not banned yet. */
        boolean ban(BitSet gifts) {
            BitSet fresh = (BitSet) gifts.clone();
            fresh.andNot(banned);
            banned.or(fresh);
            return !fresh.isEmpty();
        }

        /** Whether passes may not give demand to {@code proc}. */
        boolean dropped(int proc) {
            return dropped.get(proc);
        }

        /** Drops {@code proc} until {@link #restore}. */
        void drop(int proc) {
            dropped.set(proc);
        }

        /** Gives every dropped process back. */
        void restore() {
            dropped.clear();
        }

        /** Whether this attempt is a retry: an order's pattern dropped, or loops counted first. */
        boolean retrying() {
            return loopFirst || !dropped.isEmpty();
        }

        /** Whether a proof said that no choice of patterns plans the whole amount ({@link RecipeBound}). */
        boolean ruled() {
            return ruled;
        }

        void rule(boolean proved) {
            ruled |= proved;
        }

        /** Whether passes count a key's loops before its stock. */
        boolean loopFirst() {
            return loopFirst;
        }

        void loopFirst(boolean first) {
            loopFirst = first;
        }
    }
}
