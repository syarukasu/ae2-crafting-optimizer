package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;

/**
 * Every output entry of each node's pattern, in the pattern's order (the node's own key included), in CSR
 * layout: the entries of node {@code i} are {@code start[i]} up to {@code start[i + 1]}.
 */
record DagOutputs(int[] start, AEKey[] keys, long[] amounts) {
    int from(int node) {
        return start[node];
    }

    int to(int node) {
        return start[node + 1];
    }
}
