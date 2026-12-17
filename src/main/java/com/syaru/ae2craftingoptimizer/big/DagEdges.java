package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;

/**
 * The edges of a compiled DAG in CSR layout: the edges of node {@code i} are {@code start[i]} up to
 * {@code start[i + 1]}, in the slot order of its pattern. Each edge names the consuming slot's input, its
 * multiplier and its template amount (the amount of the slot's primary input).
 */
record DagEdges(int[] start, int[] target, long[] mult, long[] template, IPatternDetails.IInput[] input) {
    int from(int node) {
        return start[node];
    }

    int to(int node) {
        return start[node + 1];
    }

    int size() {
        return target.length;
    }
}
