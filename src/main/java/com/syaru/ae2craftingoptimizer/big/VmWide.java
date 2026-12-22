package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.math.BigInteger;

/**
 * Whether AE2's planner would see an amount beyond a long while planning a DAG. Amounts of keys AE2
 * requests once, and totals it accumulates (emitted, missing, byproducts made, stock it caches), are
 * values it certainly computes; per-request amounts of a key requested several times are only bounded
 * by their aggregate. A plan is long-safe when every bound fits, wide when a certain value does not,
 * and undecided otherwise (left to the tree planner). Only amounts decide it: the plan's bytes count the
 * DAG's nodes, not the paths of AE2's tree, so the tree's size (exponential on a diamond) never does.
 */
final class VmWide {
    static final int NARROW = 0;
    static final int WIDE = 1;
    static final int UNDECIDED = 2;

    private final boolean whole;
    private boolean certain;
    private boolean bounded;

    private VmWide(boolean whole) {
        this.whole = whole;
    }

    /** The long-safety of a whole plan's pass. */
    static int plan(VmPass pass, VmRootStock stock, BigInteger amount, boolean simulate) {
        VmWide scan = new VmWide(true);
        scan.note(amount, true);
        scan.note(VmTotals.nodes(pass).shiftLeft(3), true);
        Object2ObjectOpenHashMap<AEKey, BigInteger> made = new Object2ObjectOpenHashMap<>();
        for (int node = 0; node < pass.dag().size(); node++) {
            if (pass.table().requested(node)) {
                scan.node(pass, stock, node);
                scan.totals(pass, node, simulate);
                VmWide.byproducts(pass, stock, node, made);
            }
        }
        for (BigInteger total : made.values()) {
            scan.note(total, true);
        }
        scan.certain |= stock.network().wide() && VmFamilies.wide(pass, stock.network());
        return scan.verdict();
    }

    private int verdict() {
        if (certain) {
            return WIDE;
        }
        return bounded ? UNDECIDED : NARROW;
    }

    /** Whether every per-request amount of a subtree's pass, bounded by its aggregate, fits a long. */
    static boolean narrow(VmPass pass, VmStock stock) {
        VmWide scan = new VmWide(false);
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            if (pass.table().requested(node)) {
                scan.node(pass, stock, node);
            }
        }
        return !scan.bounded;
    }

    private void note(BigInteger value, boolean sure) {
        if (Guard.outside(value)) {
            certain |= sure;
            bounded |= !sure;
        }
    }

    private void node(VmPass pass, VmStock stock, int node) {
        VmTable table = pass.table();
        boolean once = whole && table.requests()[node].equals(BigInteger.ONE);
        note(table.demand()[node], once);
        note(table.rest()[node], once);
        BigInteger crafts = table.crafts()[node];
        if (crafts == null) {
            return;
        }
        DagNodes nodes = pass.dag().nodes();
        note(table.rest()[node].add(BigInteger.valueOf(nodes.out()[node] - 1)), once);
        DagEdges edges = pass.dag().edges();
        for (int edge = edges.from(node); edge < edges.to(node); edge++) {
            note(crafts.multiply(BigInteger.valueOf(edges.mult()[edge])), once);
        }
        DagOutputs outputs = pass.dag().outputs();
        BigInteger peak = stock.available(node).subtract(table.taken()[node]);
        for (int entry = outputs.from(node); entry < outputs.to(node); entry++) {
            BigInteger made = crafts.multiply(BigInteger.valueOf(outputs.amounts()[entry]));
            note(made, once);
            peak = outputs.keys()[entry].equals(nodes.keys()[node]) ? peak.add(made) : peak;
        }
        note(peak, once);
    }

    /** Emitted and (in a simulation) missing totals, which AE2 accumulates per key. */
    private void totals(VmPass pass, int node, boolean simulate) {
        DagNodes nodes = pass.dag().nodes();
        boolean emits = nodes.is(node, DagNodes.EMIT);
        if (emits || simulate && !nodes.is(node, DagNodes.CRAFT)) {
            note(pass.table().rest()[node], true);
        }
    }

    /** What the crafts add to each secondary output's stock, accumulated over every node making it. */
    private static void byproducts(VmPass pass, VmRootStock stock, int node,
            Object2ObjectOpenHashMap<AEKey, BigInteger> made) {
        BigInteger crafts = pass.table().crafts()[node];
        if (crafts == null) {
            return;
        }
        DagOutputs outputs = pass.dag().outputs();
        AEKey own = pass.dag().nodes().keys()[node];
        for (int entry = outputs.from(node); entry < outputs.to(node); entry++) {
            AEKey key = outputs.keys()[entry];
            if (!key.equals(own)) {
                BigInteger amount = crafts.multiply(BigInteger.valueOf(outputs.amounts()[entry]));
                made.put(key, made.getOrDefault(key, stock.outputStock(entry)).add(amount));
            }
        }
    }
}
