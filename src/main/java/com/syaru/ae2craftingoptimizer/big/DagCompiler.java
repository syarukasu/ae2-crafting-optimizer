package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

/**
 * Compiles the keys reachable from a root into a {@link CompiledDag}, or gives null when AE2's planner
 * would not treat the tree deterministically (see {@link DagChecks}, {@link DagDiscovery} and
 * {@link DagFamilies}): the calculation then keeps its own tree planner.
 */
final class DagCompiler {
    private DagCompiler() {
    }

    static CompiledDag compile(DagSource source, AEKey root, IPatternDetails rootPattern) {
        DagDiscovery found = new DagDiscovery(source);
        if (!found.run(root, rootPattern)) {
            return null;
        }
        int[] position = new int[found.count()];
        for (int i = 0; i < position.length; i++) {
            position[found.atPosition(i)] = i;
        }
        DagNodes nodes = DagBuilder.nodes(found);
        DagEdges edges = DagBuilder.edges(found, position);
        DagBuilder.templates(nodes, edges);
        DagOutputs outputs = DagBuilder.outputs(nodes);
        if (!crafted(nodes) || !byproducts(found, nodes, outputs)) {
            return null;
        }
        DagFamilies families = DagFamilies.of(outputs);
        if (!families.noValidAlternate(nodes, edges, source.level())) {
            return null;
        }
        CompiledDag.Index index = new CompiledDag.Index(footprint(nodes, edges, outputs),
                snapshot(nodes, edges, outputs), flags(nodes, families));
        return new CompiledDag(nodes, edges, outputs, index);
    }

    /** A crafted node is requested in one template amount that divides what one craft makes. */
    private static boolean crafted(DagNodes nodes) {
        for (int node = 0; node < nodes.size(); node++) {
            boolean craft = nodes.is(node, DagNodes.CRAFT);
            if (craft && (nodes.is(node, DagNodes.MIXED) || nodes.out()[node] % nodes.template()[node] != 0)) {
                return false;
            }
        }
        return true;
    }

    /** No secondary output is itself a node of the DAG (a byproduct the DAG would consume). */
    private static boolean byproducts(DagDiscovery found, DagNodes nodes, DagOutputs outputs) {
        for (int node = 0; node < nodes.size(); node++) {
            for (int entry = outputs.from(node); entry < outputs.to(node); entry++) {
                AEKey key = outputs.keys()[entry];
                if (!key.equals(nodes.keys()[node]) && found.id(key) >= 0) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int flags(DagNodes nodes, DagFamilies families) {
        int flags = families.distinct() ? CompiledDag.DISTINCT : 0;
        boolean uniform = true;
        boolean integral = true;
        for (int node = 0; node < nodes.size(); node++) {
            uniform &= !nodes.is(node, DagNodes.MIXED);
            integral &= nodes.is(node, DagNodes.INTEGRAL);
        }
        return flags | (uniform ? CompiledDag.UNIFORM : 0) | (integral ? CompiledDag.INTEGRAL : 0);
    }

    /** Every output and primary input of the DAG's patterns but the root's own key. */
    private static ObjectOpenHashSet<AEKey> footprint(DagNodes nodes, DagEdges edges, DagOutputs outputs) {
        ObjectOpenHashSet<AEKey> footprint = new ObjectOpenHashSet<>();
        for (AEKey key : outputs.keys()) {
            footprint.add(key);
        }
        for (int edge = 0; edge < edges.size(); edge++) {
            footprint.add(nodes.keys()[edges.target()[edge]]);
        }
        footprint.remove(nodes.keys()[0]);
        return footprint;
    }

    /** The root, every possible input of every slot and every output: all families a plan may read. */
    private static AEKey[] snapshot(DagNodes nodes, DagEdges edges, DagOutputs outputs) {
        ObjectOpenHashSet<AEKey> keys = new ObjectOpenHashSet<>();
        keys.add(nodes.keys()[0]);
        for (AEKey key : outputs.keys()) {
            keys.add(key);
        }
        for (IPatternDetails.IInput input : edges.input()) {
            for (GenericStack stack : input.getPossibleInputs()) {
                keys.add(stack.what());
            }
        }
        return keys.toArray(new AEKey[0]);
    }
}
