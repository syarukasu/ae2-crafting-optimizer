package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * A tree node planned on the DAG VM: its DAG (rooted at {@code index}) and the union of the keys its
 * requests reached so far. The node counts as itself plus each key of the union below it once (the plan's
 * nodes, as {@link VmBytes} counts them). A node the tree planner takes over hands its children the union.
 */
final class VmTrace {
    /** A node the VM never plans. */
    static final VmTrace NONE = new VmTrace(null, 0, new BitSet());

    private final CompiledDag dag;
    private final int index;
    private final BitSet union;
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

    /** Takes the keys a request of the node reached into the union. */
    void absorb(VmPass pass) {
        for (int node = pass.root(); node < dag.size(); node++) {
            if (pass.table().requested(node)) {
                union.set(node);
            }
        }
    }

    /** The trace of the node in slot {@code slot} below this one, when the tree builds this node's children. */
    VmTrace child(int slot) {
        DagEdges edges = dag.edges();
        return new VmTrace(dag, edges.target()[edges.from(index) + slot], (BitSet) union.clone());
    }

    /** The plan nodes standing for this node: itself and each key of the union reachable below it, once. */
    BigInteger count() {
        DagEdges edges = dag.edges();
        BitSet seen = new BitSet();
        IntArrayList stack = IntArrayList.of(index);
        seen.set(index);
        while (!stack.isEmpty()) {
            int node = stack.popInt();
            for (int edge = edges.from(node); union.get(node) && edge < edges.to(node); edge++) {
                visit(edges.target()[edge], seen, stack);
            }
        }
        return BigInteger.valueOf(seen.cardinality());
    }

    private void visit(int child, BitSet seen, IntArrayList stack) {
        if (union.get(child) && !seen.get(child)) {
            seen.set(child);
            stack.push(child);
        }
    }
}
