package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** The totals of a pass: plan nodes, crafts, and whether anything is missing. */
final class VmTotals {
    private VmTotals() {
    }

    /** The plan's nodes: each key the pass requested, once. */
    static BigInteger nodes(VmPass pass) {
        long total = 0;
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            total += pass.table().requested(node) ? 1 : 0;
        }
        return BigInteger.valueOf(total);
    }

    static BigInteger crafts(VmPass pass) {
        BigInteger total = BigInteger.ZERO;
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            BigInteger crafts = pass.table().crafts()[node];
            total = crafts == null ? total : total.add(crafts);
        }
        return total;
    }

    /** Whether any leaf was left short (an attempt that is not a simulation fails). */
    static boolean missing(VmPass pass) {
        DagNodes nodes = pass.dag().nodes();
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            boolean leaf = !nodes.is(node, DagNodes.CRAFT) && !nodes.is(node, DagNodes.EMIT);
            if (leaf && pass.table().requested(node) && pass.table().rest()[node].signum() > 0) {
                return true;
            }
        }
        return false;
    }
}
