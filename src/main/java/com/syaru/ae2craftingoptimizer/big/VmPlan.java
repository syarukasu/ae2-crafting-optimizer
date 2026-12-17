package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import java.math.BigInteger;

/**
 * A whole plan's exact pass as a {@link BigPlan}: AE2's amounts, crafts, flags and root needs, with the VM's
 * exact byte count ({@link VmBytes}) and the crafts in dependency order (every key after the keys its
 * crafts take).
 */
final class VmPlan {
    private VmPlan() {
    }

    /**
     * The plan of the last pass, or null when its long-safety is not decided: an amount AE2 might note beyond
     * a long only in some request order, or a byte count AE2's tree might take beyond a long.
     */
    static BigPlan build(VmPass pass, VmRootStock stock, BigInteger amount, boolean simulate) {
        int wide = VmWide.plan(pass, stock, amount, simulate);
        BigInteger exact = VmBytes.exact(pass, VmTotals.nodes(pass).shiftLeft(3)).exact();
        BigInteger tree = VmBytes.exact(pass, VmTotals.treeNodes(pass).shiftLeft(3)).exact();
        if (wide == VmWide.UNDECIDED || Guard.outside(exact) != Guard.outside(tree)) {
            return null;
        }
        boolean safe = wide == VmWide.NARROW && !Guard.outside(exact);
        return new BigPlan(pass.dag().nodes().keys()[0], amount, exact, VmBytes.saturated(exact), flags(simulate, safe),
                items(pass, simulate));
    }

    private static int flags(boolean simulate, boolean safe) {
        return (simulate ? BigPlan.SIMULATION : 0) | (safe ? BigPlan.LONG_SAFE : 0);
    }

    private static BigPlan.Items items(VmPass pass, boolean simulate) {
        BigCounter missing = simulate ? rests(pass, 0) : new BigCounter();
        return new BigPlan.Items(used(pass), rests(pass, DagNodes.EMIT), missing, crafts(pass), rootNeeds(pass));
    }

    private static BigCounter used(VmPass pass) {
        BigCounter used = new BigCounter();
        for (int node = 0; node < pass.dag().size(); node++) {
            BigInteger taken = pass.table().taken()[node];
            if (taken != null && taken.signum() > 0) {
                used.add(pass.dag().nodes().keys()[node], taken);
            }
        }
        return used;
    }

    /** What emitters emitted ({@code kind} EMIT) or leaves lacked ({@code kind} 0). */
    private static BigCounter rests(VmPass pass, int kind) {
        BigCounter rests = new BigCounter();
        DagNodes nodes = pass.dag().nodes();
        for (int node = 0; node < pass.dag().size(); node++) {
            BigInteger rest = pass.table().rest()[node];
            int own = nodes.flags()[node] & (DagNodes.EMIT | DagNodes.CRAFT);
            if (own == kind && rest != null && rest.signum() > 0) {
                rests.add(nodes.keys()[node], rest);
            }
        }
        return rests;
    }

    private static Object2ObjectLinkedOpenHashMap<IPatternDetails, BigInteger> crafts(VmPass pass) {
        Object2ObjectLinkedOpenHashMap<IPatternDetails, BigInteger> crafts = new Object2ObjectLinkedOpenHashMap<>();
        VmOrder.postorder(pass.dag(), 0, pass.expanded(),
                node -> crafts.put(pass.dag().nodes().patterns()[node], pass.table().crafts()[node]));
        return crafts;
    }

    /** What the root's crafts take from the level below, in request units per slot key. */
    private static BigCounter rootNeeds(VmPass pass) {
        BigCounter needs = new BigCounter();
        BigInteger crafts = pass.table().crafts()[0];
        if (crafts == null) {
            return needs;
        }
        DagEdges edges = pass.dag().edges();
        for (int edge = edges.from(0); edge < edges.to(0); edge++) {
            needs.add(pass.dag().nodes().keys()[edges.target()[edge]],
                    crafts.multiply(BigInteger.valueOf(edges.mult()[edge])));
        }
        return needs;
    }
}
