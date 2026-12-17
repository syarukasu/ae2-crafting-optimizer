package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.GenericStack;

/** The families of the stock a whole plan's tree would read (and cache in its simulation state). */
final class VmFamilies {
    private VmFamilies() {
    }

    /** Whether a family the plan reads holds an amount beyond a long. */
    static boolean wide(VmPass pass, BigStock network) {
        CompiledDag dag = pass.dag();
        if (network.wideFamily(dag.nodes().keys()[0])) {
            return true;
        }
        for (int node = 0; node < dag.size(); node++) {
            if (pass.expanded().get(node) && expandedWide(dag, node, network)) {
                return true;
            }
        }
        return false;
    }

    private static boolean expandedWide(CompiledDag dag, int node, BigStock network) {
        DagOutputs outputs = dag.outputs();
        for (int entry = outputs.from(node); entry < outputs.to(node); entry++) {
            if (network.wideFamily(outputs.keys()[entry])) {
                return true;
            }
        }
        DagEdges edges = dag.edges();
        for (int edge = edges.from(node); edge < edges.to(node); edge++) {
            if (inputWide(edges.input()[edge].getPossibleInputs(), network)) {
                return true;
            }
        }
        return false;
    }

    private static boolean inputWide(GenericStack[] possible, BigStock network) {
        for (GenericStack stack : possible) {
            if (network.wideFamily(stack.what())) {
                return true;
            }
        }
        return false;
    }
}
