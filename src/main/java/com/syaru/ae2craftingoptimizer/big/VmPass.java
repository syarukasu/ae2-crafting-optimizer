package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * One exact pass of the DAG VM over the nodes below {@code root} in topological order: per key the
 * stock step, then emission, crafting or what is missing, AE2's totals for every request of the tree
 * aggregated per key. A pass is exact only while AE2's per-request decisions cannot depend on the
 * order of the requests: every request of a crafted key either finds its stock covering all demand,
 * or is sure to craft ({@code run} returns false otherwise, and the tree planner takes over).
 */
final class VmPass {
    private final CompiledDag dag;
    private VmStock stock;
    private final VmTable table;
    private final BitSet expanded = new BitSet();
    private int root;
    private long rootTemplate;

    VmPass(CompiledDag dag, VmStock stock) {
        this.dag = dag;
        this.stock = stock;
        this.table = VmTable.of(dag.size());
    }

    /** Reads the stock from {@code source} in later passes (a subtree's simulation state changes per request). */
    VmPass using(VmStock source) {
        this.stock = source;
        return this;
    }

    /** Plans a request of {@code units} templates of {@code template} at {@code from}; false when inexact. */
    boolean run(int from, BigInteger units, long template, IPatternDetails.IInput input) {
        table.clear();
        expanded.clear();
        root = from;
        rootTemplate = template;
        table.demand()[from] = units.multiply(BigInteger.valueOf(template));
        table.requests()[from] = BigInteger.ONE;
        table.minimum()[from] = units;
        if (input != null && stock.alternate(from, -1, input)) {
            return false;
        }
        for (int node = from; node < dag.size(); node++) {
            if (table.requested(node) && !visit(node)) {
                return false;
            }
        }
        return true;
    }

    private boolean visit(int node) {
        DagNodes nodes = dag.nodes();
        BigInteger have = stock.available(node);
        if (node != root && nodes.is(node, DagNodes.MIXED)) {
            return mixed(node, have);
        }
        long template = node == root ? rootTemplate : nodes.template()[node];
        BigInteger units = BigInteger.valueOf(template);
        BigInteger availableUnits = have.divide(units);
        BigInteger restUnits = table.demand()[node].divide(units).subtract(availableUnits).max(BigInteger.ZERO);
        table.rest()[node] = restUnits.multiply(units);
        table.taken()[node] = table.demand()[node].subtract(table.rest()[node]);
        boolean crafts = nodes.is(node, DagNodes.CRAFT) && restUnits.signum() > 0;
        return !crafts || craft(node, availableUnits, restUnits, template);
    }

    /** A leaf or emitter requested in several template amounts: exact only with no stock or enough of it. */
    private boolean mixed(int node, BigInteger have) {
        BigInteger demand = table.demand()[node];
        if (have.signum() != 0 && have.compareTo(demand) < 0) {
            return false;
        }
        table.taken()[node] = have.signum() == 0 ? BigInteger.ZERO : demand;
        table.rest()[node] = demand.subtract(table.taken()[node]);
        return true;
    }

    /**
     * Crafts what the stock left. With several requests, every one must craft: no request may be covered by
     * the stock (stock below the smallest request) or by an earlier request's surplus (smallest request at
     * least one craft, or crafts without surplus).
     */
    private boolean craft(int node, BigInteger availableUnits, BigInteger restUnits, long template) {
        long made = dag.nodes().out()[node];
        long outUnits = made / template;
        if (made % template != 0) {
            return false;
        }
        BigInteger out = BigInteger.valueOf(outUnits);
        BigInteger crafts = VmTable.ceilDiv(restUnits, out);
        table.crafts()[node] = crafts;
        expanded.set(node);
        if (table.requests()[node].equals(BigInteger.ONE)) {
            return propagate(node, crafts, crafts);
        }
        BigInteger minimum = table.minimum()[node];
        if (!everyRequestCrafts(availableUnits, minimum, out)) {
            return false;
        }
        BigInteger left = minimum.subtract(availableUnits.max(out.subtract(BigInteger.ONE)));
        BigInteger least = left.signum() > 0 ? VmTable.ceilDiv(left, out) : BigInteger.ONE;
        return propagate(node, crafts, least);
    }

    /** Stock below the smallest request, and no request covered by an earlier one's surplus. */
    private static boolean everyRequestCrafts(BigInteger availableUnits, BigInteger minimum, BigInteger out) {
        return availableUnits.compareTo(minimum) < 0 && (out.equals(BigInteger.ONE) || minimum.compareTo(out) >= 0);
    }

    private boolean propagate(int node, BigInteger crafts, BigInteger leastTimes) {
        DagEdges edges = dag.edges();
        BigInteger requests = table.requests()[node];
        for (int edge = edges.from(node); edge < edges.to(node); edge++) {
            int child = edges.target()[edge];
            if (stock.alternate(child, edge, edges.input()[edge])) {
                return false;
            }
            BigInteger mult = BigInteger.valueOf(edges.mult()[edge]);
            BigInteger units = mult.multiply(crafts);
            table.demand()[child] = VmTable.plus(table.demand()[child],
                    units.multiply(BigInteger.valueOf(edges.template()[edge])));
            table.requests()[child] = VmTable.plus(table.requests()[child], requests);
            table.minimum()[child] = VmTable.lower(table.minimum()[child], mult.multiply(leastTimes.max(BigInteger.ONE)));
        }
        return true;
    }

    CompiledDag dag() {
        return dag;
    }

    VmTable table() {
        return table;
    }

    /** The crafted nodes of the last pass (each one's every request crafts). */
    BitSet expanded() {
        return expanded;
    }

    int root() {
        return root;
    }

    long rootTemplate() {
        return rootTemplate;
    }
}
