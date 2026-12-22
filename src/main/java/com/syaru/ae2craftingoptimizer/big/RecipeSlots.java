package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * What a slot may take in a mix's floating plans ({@link RecipeMix}): its own key, crafted where the stock lacks it, or
 * the stock of another key of the graph it accepts (a substitute is never crafted for it, as in an exact pass); and
 * whether the stock holds no substitute of it at all
 * ({@link RecipeRun#plain}).
 */
final class RecipeSlots {
    private static final int[] NONE = new int[0];
    private final RecipeRun run;
    private final RecipeLedger stock;
    private final int[][] others;

    RecipeSlots(RecipeRun run, RecipeLedger stock) {
        this.run = run;
        this.stock = stock;
        RecipeGraph graph = run.graph();
        this.others = new int[graph.edges().size()][];
        for (int edge = 0; edge < others.length; edge++) {
            others[edge] = others(graph, edge);
        }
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
        return run.plain(edge, stock);
    }

    /**
     * The substitute whose stock slot {@code edge} takes in a plan, where its stock costs less ({@code stocked}) than its
     * own key ({@code price}), else -1 (its own key: only it is crafted).
     */
    int substitute(int edge, double[] price, double[] stocked) {
        int key = -1;
        double least = price[run.graph().edges().target(edge)];
        for (int other : others[edge]) {
            if (stocked[other] < least) {
                least = stocked[other];
                key = other;
            }
        }
        return key;
    }
}
