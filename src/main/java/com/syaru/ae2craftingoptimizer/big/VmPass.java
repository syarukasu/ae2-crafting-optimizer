package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * One exact pass of the DAG VM over the nodes below {@code root} in topological order: per key the
 * stock step, then emission, crafting or what is missing, AE2's totals for every request of the tree
 * aggregated per key. Per key the totals do not depend on the order of the tree's requests (stock and
 * the surplus of earlier crafts are one pool, taken in whole templates of one amount, and AE2 crafts
 * only what the pool lacks), so crafts, used, missing and emitted amounts are AE2's whatever the order.
 * {@code run} returns false only where the plan itself could differ: a substitute in stock, a template
 * that does not divide a craft, or a key requested in several template amounts with partial stock.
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
        return !crafts || craft(node, restUnits, template);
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

    /** Crafts what the stock left: {@code ceil(rest / out)}, AE2's total over every request of the key. */
    private boolean craft(int node, BigInteger restUnits, long template) {
        long made = dag.nodes().out()[node];
        if (made % template != 0) {
            return false;
        }
        BigInteger crafts = VmTable.ceilDiv(restUnits, BigInteger.valueOf(made / template));
        table.crafts()[node] = crafts;
        expanded.set(node);
        return propagate(node, crafts);
    }

    /**
     * The crafts' demand on each input, and an upper bound of the tree requests of each input (every
     * request of a crafted key taken as crafting), read only as whether a key is requested once.
     */
    private boolean propagate(int node, BigInteger crafts) {
        DagEdges edges = dag.edges();
        BigInteger requests = table.requests()[node];
        for (int edge = edges.from(node); edge < edges.to(node); edge++) {
            int child = edges.target()[edge];
            if (stock.alternate(child, edge, edges.input()[edge])) {
                return false;
            }
            BigInteger units = BigInteger.valueOf(edges.mult()[edge]).multiply(crafts);
            table.demand()[child] = VmTable.plus(table.demand()[child],
                    units.multiply(BigInteger.valueOf(edges.template()[edge])));
            table.requests()[child] = VmTable.plus(table.requests()[child], requests);
        }
        return true;
    }

    CompiledDag dag() {
        return dag;
    }

    VmTable table() {
        return table;
    }

    /** The crafted nodes of the last pass (crafts above zero). */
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
