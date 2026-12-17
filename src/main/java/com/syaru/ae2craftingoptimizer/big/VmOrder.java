package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.BitSet;
import java.util.function.IntConsumer;

/**
 * The order AE2's tree first completes each crafted key in: a depth-first walk in slot order through
 * crafted nodes only, each visited once, reporting nodes in postorder. Every request of a crafted node
 * crafts in an exact pass, so its first request in tree order completes its whole sub-DAG first.
 */
final class VmOrder {
    private VmOrder() {
    }

    static void postorder(CompiledDag dag, int root, BitSet expanded, IntConsumer visit) {
        if (!expanded.get(root)) {
            return;
        }
        DagEdges edges = dag.edges();
        BitSet seen = new BitSet();
        IntArrayList stack = IntArrayList.of(root);
        IntArrayList slots = IntArrayList.of(0);
        seen.set(root);
        while (!stack.isEmpty()) {
            int node = stack.topInt();
            int slot = slots.popInt();
            if (edges.from(node) + slot == edges.to(node)) {
                visit.accept(stack.popInt());
                continue;
            }
            slots.push(slot + 1);
            int child = edges.target()[edges.from(node) + slot];
            if (expanded.get(child) && !seen.get(child)) {
                seen.set(child);
                stack.push(child);
                slots.push(0);
            }
        }
    }
}
