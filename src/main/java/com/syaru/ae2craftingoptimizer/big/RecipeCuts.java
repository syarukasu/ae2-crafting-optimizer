package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Arrays;
import java.util.BitSet;

/**
 * Cuts a graph's cycles where given crafts do not go. A pass visits a key once, so of keys made of each other (a block of
 * ingots and ingots of a block, a gas and its liquid) it crafts each of those after it alone; a slot that takes one before
 * it, a back slot, gets only what the stock has. Which slots those are is the chance of the walk that found the graph
 * ({@link RecipeDiscovery}), and an order may need just such a one. What goes round a cycle makes nothing (but where a
 * cycle makes more than it takes), so it is left out of the crafts first; then every key can come after the keys whose
 * crafts take it, and no slot of those crafts goes back.
 */
final class RecipeCuts {
    /** The most cycles left out of an order's crafts; each costs a walk of the graph. */
    private static final int MOST = 256;
    /** What is left of a craft count after a cycle is taken out of it and stands for none. */
    private static final double NONE = 1e-9;
    private final RecipeGraph graph;
    private final double[] crafts;

    private RecipeCuts(RecipeGraph graph, double[] crafts) {
        this.graph = graph;
        this.crafts = crafts;
    }

    /** {@code graph} where no slot of {@code crafts} goes back, else cut so; what goes round is taken out of them. */
    static RecipeGraph along(RecipeGraph graph, PlanWorld world, double[] crafts) {
        RecipeCuts cuts = new RecipeCuts(graph, crafts);
        for (int tries = 0; tries < MOST && cuts.straighten(); tries++) {
            // Each takes one cycle out.
        }
        int[] rank = cuts.rank();
        BitSet back = cuts.back(rank);
        return back.equals(graph.edges().back()) ? graph : graph.cut(world, back, rank);
    }

    /** The shares that give each process of {@code graph} what {@code crafts} make. */
    static RecipeShares shares(RecipeGraph graph, double[] crafts) {
        double[] made = new double[crafts.length];
        for (int proc = 0; proc < made.length; proc++) {
            made[proc] = crafts[proc] * graph.net(proc).doubleValue();
        }
        int[] chosen = new int[graph.size()];
        Arrays.fill(chosen, -1);
        return RecipeShares.whole(made, chosen);
    }

    /**
     * Takes one cycle out of the crafts, as much of it as the least of them is, or, where a double does not hold how much that
     * is, all of its crafts; whether there was one.
     */
    private boolean straighten() {
        IntArrayList cycle = new Walk().cycle();
        double[] part = new double[cycle.size()];
        double flow = 1;
        double most = Double.POSITIVE_INFINITY;
        for (int i = 0; i < part.length; i++) {
            int proc = graph.procs().of(cycle.getInt(i));
            part[i] = flow / graph.net(proc).doubleValue();
            flow = part[i] * graph.edges().use(cycle.getInt(i));
            most = Math.min(most, crafts[proc] / part[i]);
        }
        for (int i = 0; i < part.length; i++) {
            int proc = graph.procs().of(cycle.getInt(i));
            double left = crafts[proc] - part[i] * most;
            crafts[proc] = Double.isFinite(left) && left > crafts[proc] * NONE ? left : 0;
        }
        return part.length > 0;
    }

    /** Each key's place, after every key whose crafts take it; near its place in the graph otherwise. */
    private int[] rank() {
        Walk walk = new Walk();
        for (int at = graph.size() - 1; at >= 0; at--) {
            walk.down(graph.order()[at]);
        }
        int[] rank = new int[graph.size()];
        for (int i = 0; i < rank.length; i++) {
            rank[walk.done.getInt(i)] = rank.length - 1 - i;
        }
        return rank;
    }

    /** The slots that go back where the keys come in the order of {@code rank}: of keys on one cycle alone. */
    private BitSet back(int[] rank) {
        int[] component = new Components(graph).of();
        BitSet back = new BitSet();
        for (int edge = 0; edge < graph.edges().size(); edge++) {
            int owner = graph.procs().owner(graph.procs().of(edge));
            int target = graph.edges().target(edge);
            back.set(edge, component[owner] == component[target] && rank[owner] >= rank[target]);
        }
        return back;
    }

    /** A depth first walk of the keys over the slots of the crafts. */
    private final class Walk {
        private final int[] slot = new int[graph.size()];
        private final BitSet open = new BitSet();
        private final BitSet seen = new BitSet();
        private final IntArrayList path = new IntArrayList();
        /** The keys walked to their end, each after every key its crafts take. */
        private final IntArrayList done = new IntArrayList();

        /** The slots of a cycle, each of a process that makes the key the slot before it takes; empty for none. */
        IntArrayList cycle() {
            int closes = -1;
            for (int node = 0; node < slot.length && closes < 0; node++) {
                closes = down(node);
            }
            IntArrayList cycle = new IntArrayList();
            for (int i = closes < 0 ? path.size() : path.indexOf(closes); i < path.size(); i++) {
                cycle.add(slot[path.getInt(i)] - 1);
            }
            return cycle;
        }

        /** Walks down from {@code root}; the key on the path that a slot goes back to, where the walk stops, or -1. */
        int down(int root) {
            enter(root);
            while (!path.isEmpty()) {
                int node = path.topInt();
                int target = next(node);
                if (target < 0) {
                    open.clear(path.popInt());
                    done.add(node);
                } else if (open.get(target)) {
                    return target;
                } else {
                    enter(target);
                }
            }
            return -1;
        }

        private void enter(int node) {
            if (!seen.get(node)) {
                seen.set(node);
                open.set(node);
                path.push(node);
                slot[node] = graph.firstSlot(node);
            }
        }

        /** The key the next slot of {@code node}'s crafts takes that is not walked to its end, or -1. */
        private int next(int node) {
            while (slot[node] < graph.lastSlot(node)) {
                int edge = slot[node]++;
                int target = graph.edges().target(edge);
                boolean goes = target != node && crafts[graph.procs().of(edge)] > 0;
                if (goes && (open.get(target) || !seen.get(target))) {
                    return target;
                }
            }
            return -1;
        }
    }

    /** The keys that lead to each other over any slots (Tarjan's strongly connected components). */
    private static final class Components {
        private final RecipeGraph graph;
        private final int[] component;
        private final int[] index;
        private final int[] low;
        private final IntArrayList stack = new IntArrayList();
        private int next = 1;

        Components(RecipeGraph graph) {
            this.graph = graph;
            this.component = new int[graph.size()];
            this.index = new int[graph.size()];
            this.low = new int[graph.size()];
            Arrays.fill(component, -1);
        }

        /** Per key, one of the keys of its component. */
        int[] of() {
            for (int node = 0; node < index.length; node++) {
                if (index[node] == 0) {
                    walk(node);
                }
            }
            return component;
        }

        private void walk(int root) {
            IntArrayList path = new IntArrayList();
            IntArrayList slots = new IntArrayList();
            enter(root, path, slots);
            while (!path.isEmpty()) {
                int node = path.topInt();
                int edge = slots.popInt();
                if (edge < graph.lastSlot(node)) {
                    slots.push(edge + 1);
                    follow(node, graph.edges().target(edge), path, slots);
                } else {
                    leave(path);
                }
            }
        }

        private void enter(int node, IntArrayList path, IntArrayList slots) {
            index[node] = next;
            low[node] = next++;
            stack.push(node);
            path.push(node);
            slots.push(graph.firstSlot(node));
        }

        private void follow(int node, int target, IntArrayList path, IntArrayList slots) {
            if (index[target] == 0) {
                enter(target, path, slots);
            } else if (component[target] < 0) {
                low[node] = Math.min(low[node], index[target]);
            }
        }

        private void leave(IntArrayList path) {
            int node = path.popInt();
            if (!path.isEmpty()) {
                low[path.topInt()] = Math.min(low[path.topInt()], low[node]);
            }
            int member = low[node] == index[node] ? -1 : node;
            while (member != node) {
                member = stack.popInt();
                component[member] = node;
            }
        }
    }
}