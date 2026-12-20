package com.syaru.ae2craftingoptimizer.big;

import java.util.BitSet;

/**
 * {@link VmPass} for a whole plan (root 0, ignored in stock) in signed longs with exact overflow checks
 * and no allocation. Every amount AE2's planner would compute or store is computed here as well (or
 * bounded from above), so a pass that finishes without overflow is long-safe; an overflow hands the
 * attempt to the exact BigInteger pass.
 */
final class VmLongPass {
    static final int EXACT = 0;
    static final int INEXACT = 1;
    static final int OVERFLOW = 2;

    private final CompiledDag dag;
    private final VmRootStock stock;
    private final VmLongTable table;
    private final BitSet expanded = new BitSet();
    private long produced;
    private boolean missing;

    VmLongPass(CompiledDag dag, VmRootStock stock) {
        this.dag = dag;
        this.stock = stock;
        this.table = VmLongTable.of(dag.size());
    }

    int run(long amount) {
        table.clear();
        expanded.clear();
        produced = 0;
        missing = false;
        table.demand()[0] = amount;
        table.requests()[0] = 1;
        try {
            for (int node = 0; node < dag.size(); node++) {
                if (table.demand()[node] > 0 && !visit(node)) {
                    return INEXACT;
                }
            }
            return totals();
        } catch (ArithmeticException overflow) {
            return OVERFLOW;
        }
    }

    private boolean visit(int node) {
        DagNodes nodes = dag.nodes();
        long have = stock.longAvailable(node);
        if (have < 0) {
            throw new ArithmeticException("stock beyond a long");
        }
        long demand = table.demand()[node];
        if (nodes.is(node, DagNodes.MIXED)) {
            return mixed(node, have, demand);
        }
        long template = nodes.template()[node];
        long units = demand / template;
        long availableUnits = have / template;
        long restUnits = units - Math.min(units, availableUnits);
        table.taken()[node] = (units - restUnits) * template;
        table.rest()[node] = restUnits * template;
        if (!nodes.is(node, DagNodes.CRAFT) || restUnits == 0) {
            missing |= restUnits > 0 && !nodes.is(node, DagNodes.EMIT);
            return true;
        }
        return craft(node, restUnits, nodes.out()[node] / template);
    }

    private boolean mixed(int node, long have, long demand) {
        if (have != 0 && have < demand) {
            return false;
        }
        table.taken()[node] = have == 0 ? 0 : demand;
        table.rest()[node] = demand - table.taken()[node];
        missing |= table.rest()[node] > 0 && !dag.nodes().is(node, DagNodes.EMIT);
        return true;
    }

    private boolean craft(int node, long restUnits, long out) {
        long crafts = VmLongTable.ceilDiv(restUnits, out);
        table.crafts()[node] = crafts;
        expanded.set(node);
        produced = Math.max(produced, Math.addExact(table.rest()[node], dag.nodes().out()[node] - 1));
        outputs(node, crafts);
        return propagate(node, crafts);
    }

    /** What the crafts put into the stock: bounded by the stock of every output plus everything made. */
    private void outputs(int node, long crafts) {
        DagOutputs outputs = dag.outputs();
        for (int entry = outputs.from(node); entry < outputs.to(node); entry++) {
            long made = Math.multiplyExact(outputs.amounts()[entry], crafts);
            produced = Math.addExact(produced, Math.addExact(made, stock.longOutputStock(entry)));
        }
    }

    private boolean propagate(int node, long crafts) {
        DagEdges edges = dag.edges();
        long requests = table.requests()[node];
        for (int edge = edges.from(node); edge < edges.to(node); edge++) {
            if (stock.alternate(edge)) {
                return false;
            }
            int child = edges.target()[edge];
            long units = Math.multiplyExact(edges.mult()[edge], crafts);
            long items = Math.multiplyExact(units, edges.template()[edge]);
            table.demand()[child] = Math.addExact(table.demand()[child], items);
            table.requests()[child] = Math.addExact(table.requests()[child], requests);
        }
        return true;
    }

    /**
     * Whether the plan's counts all fit a long: its crafts, and its bytes as {@link VmBytes} counts them, 8 per item
     * divided by each key's amount per byte (rounded up per key, a bound of the exact sum) and one per craft, plus 8 per
     * node of AE2's tree (bounded by the requests, which bound the VM's own nodes too).
     */
    private int totals() {
        long requests = 0;
        long crafts = 0;
        long bytes = 0;
        int[] perByte = dag.nodes().perByte();
        for (int node = 0; node < dag.size(); node++) {
            requests = Math.addExact(requests, table.requests()[node]);
            crafts = Math.addExact(crafts, table.crafts()[node]);
            bytes = Math.addExact(bytes, itemBytes(Math.multiplyExact(table.demand()[node], 8), perByte[node]));
        }
        long total = Math.addExact(Math.multiplyExact(requests, 8), Math.addExact(crafts, bytes));
        return total >= 0 ? EXACT : OVERFLOW;
    }

    /** {@code items} (8 per item, never negative) divided by {@code perByte}, rounded up. */
    private static long itemBytes(long items, int perByte) {
        long per = Math.max(perByte, 1);
        return items / per + (items % per == 0 ? 0 : 1);
    }

    VmLongTable table() {
        return table;
    }

    BitSet expanded() {
        return expanded;
    }

    /** Whether the last pass left anything missing (an attempt that is not a simulation fails). */
    boolean missing() {
        return missing;
    }
}
