package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.BitSet;

/**
 * What a slot may take in a mix's floating plans ({@link RecipeMix}): its own key, crafted where the stock lacks it, or
 * the stock of another key of the graph it accepts (a substitute is never crafted for it, as in an exact pass);
 * whether the stock holds no substitute of it at all ({@link RecipeRun#plain}); in floating point, how many items of
 * its key one craft takes by it (forward slots only) and each process's net make and seed; and which processes need
 * stock alone (a seed, or a back slot round a cycle).
 */
final class RecipeSlots {
    private static final int[] NONE = new int[0];
    private final RecipeGraph graph;
    private final int[][] others;
    private final double[] slot;
    private final BitSet plain = new BitSet();
    private final BitSet round = new BitSet();
    private final double[] process;

    RecipeSlots(RecipeRun run, RecipeLedger stock) {
        this.graph = run.graph();
        RecipeGraph.Edges edges = graph.edges();
        this.others = new int[edges.size()][];
        this.slot = new double[edges.size()];
        for (int edge = 0; edge < others.length; edge++) {
            others[edge] = others(graph, edge);
            boolean forward = edges.forward(edge) && edges.target(edge) >= 0;
            slot[edge] = forward ? (double) edges.units(edge) * edges.template(edge) : 0;
            plain.set(edge, run.plain(edge, stock));
        }
        this.process = new double[graph.procs().size() * 2];
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            process[2 * proc] = graph.net(proc).doubleValue();
            process[2 * proc + 1] = graph.selfUse(proc).doubleValue();
            round.set(proc, rounds(proc));
        }
    }

    /** Whether a back slot of {@code proc} takes a key other than its own (a key round a cycle). */
    private boolean rounds(int proc) {
        RecipeGraph.Edges edges = graph.edges();
        int owner = graph.procs().owner(proc);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            if (edges.target(edge) >= 0 && !edges.forward(edge) && edges.target(edge) != owner) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code proc} needs stock alone: a seed of its own key, or a back slot round a cycle. */
    boolean alone(int proc) {
        return round.get(proc) || seed(proc) > 0;
    }

    /** What one craft of {@code proc} makes of its key net, in floating point. */
    double net(int proc) {
        return process[2 * proc];
    }

    /** What the first craft of {@code proc} takes of its own key, in floating point. */
    double seed(int proc) {
        return process[2 * proc + 1];
    }

    /** The items of its key one craft takes by slot {@code edge}, where it is a forward slot of a key; else zero. */
    double slot(int edge) {
        return slot[edge];
    }

    private static int[] others(RecipeGraph graph, int edge) {
        IntArrayList keys = new IntArrayList();
        for (GenericStack input : graph.edges().input(edge).getPossibleInputs()) {
            int node = graph.nodes().id(input.what());
            if (node >= 0 && node != graph.edges().target(edge) && !keys.contains(node)) {
                keys.add(node);
            }
        }
        return keys.isEmpty() ? NONE : keys.toIntArray();
    }

    /** Whether the stock holds no substitute of slot {@code edge}. */
    boolean plain(int edge) {
        return plain.get(edge);
    }

    /**
     * The substitute whose stock slot {@code edge} takes in a plan, where its stock costs less ({@code stocked}) than its
     * own key ({@code price}), else -1 (its own key: only it is crafted).
     */
    int substitute(int edge, double[] price, double[] stocked) {
        if (others[edge].length == 0) {
            return -1;
        }
        int key = -1;
        double least = price[graph.edges().target(edge)];
        for (int other : others[edge]) {
            if (stocked[other] < least) {
                least = stocked[other];
                key = other;
            }
        }
        return key;
    }
}
