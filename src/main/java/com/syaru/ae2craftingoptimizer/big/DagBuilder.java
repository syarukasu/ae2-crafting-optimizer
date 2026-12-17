package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

/**
 * The second compile step: the discovered keys laid out in topological order (reverse postorder, so the
 * root is 0 and every parent precedes its children) as flat arrays, with the CSR edges and outputs.
 */
final class DagBuilder {
    private static final GenericStack[] NO_OUTPUTS = new GenericStack[0];

    private DagBuilder() {
    }

    static DagNodes nodes(DagDiscovery found) {
        int count = found.count();
        AEKey[] keys = new AEKey[count];
        IPatternDetails[] patterns = new IPatternDetails[count];
        long[] out = new long[count];
        int[] perByte = new int[count];
        int[] flags = new int[count];
        for (int position = 0; position < count; position++) {
            int id = found.atPosition(position);
            keys[position] = found.key(id);
            patterns[position] = found.pattern(id);
            out[position] = patterns[position] == null ? 0 : DagChecks.pattern(patterns[position], keys[position]);
            perByte[position] = keys[position].getAmountPerByte();
            flags[position] = found.kind(id) | DagNodes.INTEGRAL;
        }
        long[] template = new long[count];
        return new DagNodes(keys, patterns, out, template, perByte, flags);
    }

    static DagEdges edges(DagDiscovery found, int[] position) {
        int count = found.count();
        int[] start = new int[count + 1];
        for (int node = 0; node < count; node++) {
            start[node + 1] = start[node] + found.inputs(found.atPosition(node)).length;
        }
        int total = start[count];
        DagEdges edges = new DagEdges(start, new int[total], new long[total], new long[total],
                new IPatternDetails.IInput[total]);
        for (int node = 0; node < count; node++) {
            fill(found, position, edges, node);
        }
        return edges;
    }

    private static void fill(DagDiscovery found, int[] position, DagEdges edges, int node) {
        IPatternDetails.IInput[] inputs = found.inputs(found.atPosition(node));
        for (int slot = 0; slot < inputs.length; slot++) {
            int edge = edges.from(node) + slot;
            GenericStack primary = inputs[slot].getPossibleInputs()[0];
            edges.target()[edge] = position[found.id(primary.what())];
            edges.mult()[edge] = inputs[slot].getMultiplier();
            edges.template()[edge] = primary.amount();
            edges.input()[edge] = inputs[slot];
        }
    }

    /** Each node's template amount (the root's is 1), and the MIXED and INTEGRAL flags from its in-edges. */
    static void templates(DagNodes nodes, DagEdges edges) {
        nodes.template()[0] = 1;
        for (int edge = 0; edge < edges.size(); edge++) {
            int node = edges.target()[edge];
            long amount = edges.template()[edge];
            template(nodes, node, amount);
            long bytes = Exact.mul(Exact.mul(amount, edges.mult()[edge]), 8);
            if (bytes < 0 || bytes % nodes.perByte()[node] != 0) {
                nodes.flags()[node] &= ~DagNodes.INTEGRAL;
            }
        }
    }

    private static void template(DagNodes nodes, int node, long amount) {
        long[] template = nodes.template();
        if (template[node] == 0 && !nodes.is(node, DagNodes.MIXED)) {
            template[node] = amount;
        } else if (template[node] != amount) {
            template[node] = 0;
            nodes.flags()[node] |= DagNodes.MIXED;
        }
    }

    static DagOutputs outputs(DagNodes nodes) {
        int count = nodes.size();
        int[] start = new int[count + 1];
        for (int node = 0; node < count; node++) {
            IPatternDetails pattern = nodes.patterns()[node];
            start[node + 1] = start[node] + (pattern == null ? 0 : pattern.getOutputs().length);
        }
        DagOutputs outputs = new DagOutputs(start, new AEKey[start[count]], new long[start[count]]);
        for (int node = 0; node < count; node++) {
            IPatternDetails pattern = nodes.patterns()[node];
            fill(outputs, start[node], pattern == null ? NO_OUTPUTS : pattern.getOutputs());
        }
        return outputs;
    }

    private static void fill(DagOutputs outputs, int from, GenericStack[] stacks) {
        for (int i = 0; i < stacks.length; i++) {
            outputs.keys()[from + i] = stacks[i].what();
            outputs.amounts()[from + i] = stacks[i].amount();
        }
    }
}
