package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * A tree node planned on the DAG VM: its DAG (rooted at {@code index}) and the union of the keys crafted
 * by its requests so far. AE2 builds a tree node's children once, at its first crafting request, and
 * keeps them; when every request crafts all requests of a key, the nodes built below are exactly the
 * paths through crafted keys, so the union stands for them while each request's crafted keys contain,
 * or are contained in, the union. A node whose request breaks that chain is planned by the tree, and its
 * children inherit the union.
 */
final class VmTrace {
    /** A node the VM never plans. */
    static final VmTrace NONE = new VmTrace(null, 0, new BitSet());

    private final CompiledDag dag;
    private final int index;
    private BitSet union;
    private VmPass pass;

    VmTrace(CompiledDag dag, int index, BitSet union) {
        this.dag = dag;
        this.index = index;
        this.union = union;
    }

    CompiledDag dag() {
        return dag;
    }

    int index() {
        return index;
    }

    /** The pass this node reuses for its requests (allocated once). */
    VmPass pass() {
        if (pass == null) {
            pass = new VmPass(dag, null);
        }
        return pass;
    }

    /** Takes a request's crafted keys into the union; false when neither contains the other. */
    boolean absorb(BitSet crafted) {
        if (contains(union, crafted)) {
            return true;
        }
        if (!contains(crafted, union)) {
            return false;
        }
        union = (BitSet) crafted.clone();
        return true;
    }

    /** Whether the union already holds every key {@code crafted} names. */
    boolean covers(BitSet crafted) {
        return contains(union, crafted);
    }

    private static boolean contains(BitSet outer, BitSet inner) {
        BitSet rest = (BitSet) inner.clone();
        rest.andNot(outer);
        return rest.isEmpty();
    }

    /** The trace of the node in slot {@code slot} below this one, when the tree builds this node's children. */
    VmTrace child(int slot) {
        DagEdges edges = dag.edges();
        return new VmTrace(dag, edges.target()[edges.from(index) + slot], (BitSet) union.clone());
    }

    /** The tree nodes standing for this node and everything the union built below it. */
    BigInteger count() {
        BigInteger[] counts = new BigInteger[dag.size()];
        DagEdges edges = dag.edges();
        for (int node = dag.size() - 1; node >= index; node--) {
            BigInteger total = BigInteger.ONE;
            for (int edge = edges.from(node); union.get(node) && edge < edges.to(node); edge++) {
                total = total.add(counts[edges.target()[edge]]);
            }
            counts[node] = total;
        }
        return counts[index];
    }
}
