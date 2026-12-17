package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

/**
 * A crafting tree compiled once into a DAG: every key reachable from the root appears once, whatever
 * the number of paths to it. Compiled only when AE2's planner would treat the tree deterministically
 * (one pattern per key, no container items, no output that is also an input, no cycle, no byproduct
 * the DAG itself consumes, no craftable fuzzy substitute); everything else stays with the tree planner.
 */
final class CompiledDag {
    /** No two distinct keys the DAG produces share a primary key (one new variant per family at most). */
    static final int DISTINCT = 1;
    /** Every node is requested in one template amount. */
    static final int UNIFORM = 2;
    /** Every request through an edge adds whole bytes. */
    static final int INTEGRAL = 4;

    private final DagNodes nodes;
    private final DagEdges edges;
    private final DagOutputs outputs;
    private final Index index;

    /** The keys around the DAG: the {@code notRecursive} footprint, the snapshot keys and the flags. */
    record Index(ObjectOpenHashSet<AEKey> footprint, AEKey[] snapshot, int flags) {
    }

    CompiledDag(DagNodes nodes, DagEdges edges, DagOutputs outputs, Index index) {
        this.nodes = nodes;
        this.edges = edges;
        this.outputs = outputs;
        this.index = index;
    }

    DagNodes nodes() {
        return nodes;
    }

    DagEdges edges() {
        return edges;
    }

    DagOutputs outputs() {
        return outputs;
    }

    /**
     * The keys AE2's {@code notRecursive} looks at (every output and primary input of the DAG's patterns)
     * apart from the root's own key: none may be the key of a node above the DAG's root.
     */
    boolean touches(AEKey ancestor) {
        return index.footprint().contains(ancestor);
    }

    /** The keys whose families a plan of this DAG reads from the network stock (the subset snapshot). */
    AEKey[] snapshot() {
        return index.snapshot();
    }

    boolean is(int flag) {
        return (index.flags() & flag) == flag;
    }

    int size() {
        return nodes.size();
    }
}
