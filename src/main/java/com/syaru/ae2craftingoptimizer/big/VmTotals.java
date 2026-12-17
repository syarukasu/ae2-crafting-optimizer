package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** The totals of a pass AE2's planner counts as it goes: tree nodes, crafts and byte terms. */
final class VmTotals {
    private VmTotals() {
    }

    /** Tree nodes: every request of every node is one node of AE2's tree. */
    static BigInteger nodeCount(VmPass pass) {
        BigInteger total = BigInteger.ZERO;
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            if (pass.table().requested(node)) {
                total = total.add(pass.table().requests()[node]);
            }
        }
        return total;
    }

    static BigInteger crafts(VmPass pass) {
        BigInteger total = BigInteger.ZERO;
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            BigInteger crafts = pass.table().crafts()[node];
            total = crafts == null ? total : total.add(crafts);
        }
        return total;
    }

    /** How many byte additions AE2 makes: one per node request, one per process request. */
    static BigInteger terms(VmPass pass) {
        BigInteger total = BigInteger.ZERO;
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            if (pass.table().requested(node)) {
                BigInteger requests = pass.table().requests()[node];
                total = total.add(pass.expanded().get(node) ? requests.shiftLeft(1) : requests);
            }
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
