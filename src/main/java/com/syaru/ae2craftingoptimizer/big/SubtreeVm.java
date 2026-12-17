package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * A request of a tree node planned on the DAG VM against the live simulation state: inside mixed trees
 * (a root with several patterns, policies above, ...) a deterministic subtree is planned in one pass
 * instead of node by node. The pass first decides on its own, changing no amount; only an exact pass is
 * then applied, with the state's own operations (extract, insert, emit, crafts, exact bytes), so siblings
 * see the exact surplus. Otherwise the tree planner takes the request, as before.
 */
final class SubtreeVm {
    private SubtreeVm() {
    }

    /** Plans {@code requested} units of {@code node} on the VM; false when the tree planner must. */
    static boolean request(BigNode node, BigSimState inv, BigInteger requested) throws BranchFailure {
        BigCalculation calc = node.calc();
        VmTrace trace = trace(node, calc);
        if (trace == null) {
            return false;
        }
        VmStateStock stock = new VmStateStock(inv, trace.dag().nodes(), calc.level());
        VmPass pass = trace.pass().using(stock);
        long template = node.parentInput().getPossibleInputs()[0].amount();
        if (!pass.run(trace.index(), requested, template, node.parentInput()) || !fits(pass, stock, calc)) {
            return false;
        }
        settle(pass, trace, calc);
        apply(pass, inv, calc);
        PlannerStats.SUBTREES.increment();
        return true;
    }

    /** The node's trace when the VM may plan its requests (a crafted node of a qualified DAG), else null. */
    private static VmTrace trace(BigNode node, BigCalculation calc) {
        VmTrace trace = calc.uses(BigCalculation.DAG_VM) && !calc.hasPolicies() ? node.trace() : VmTrace.NONE;
        boolean crafted = trace.dag() != null && trace.dag().nodes().is(trace.index(), DagNodes.CRAFT);
        return crafted ? trace : null;
    }

    /**
     * A request that leaves items missing outside a simulation fails as the tree's would (the state is
     * dropped by whoever catches the failure); otherwise the requested keys join the node's trace.
     */
    private static void settle(VmPass pass, VmTrace trace, BigCalculation calc) throws BranchFailure {
        if (VmTotals.missing(pass) && !calc.simulating()) {
            PlannerStats.SUBTREES.increment();
            throw BranchFailure.INSTANCE;
        }
        trace.absorb(pass);
    }

    /** Long-safety as the tree would leave it: every per-request amount fits a long, or the attempt is wide. */
    private static boolean fits(VmPass pass, VmStock stock, BigCalculation calc) {
        return calc.guard().wide() || VmWide.narrow(pass, stock);
    }

    private static void apply(VmPass pass, BigSimState inv, BigCalculation calc) throws BranchFailure {
        CompiledDag dag = pass.dag();
        for (int node = pass.root(); node < dag.size(); node++) {
            if (pass.table().requested(node)) {
                applyNode(pass, node, inv, calc);
            }
        }
        VmTable table = pass.table();
        VmOrder.postorder(dag, pass.root(), pass.expanded(),
                node -> inv.addCrafting(dag.nodes().patterns()[node], table.crafts()[node]));
        BigBytes added = VmBytes.exact(pass, BigInteger.ZERO);
        BigInteger[] value = added.rational();
        BigInteger[] whole = value[0].divideAndRemainder(value[1]);
        inv.bytes().addAll(added);
        inv.bytes().addAe(whole[1].signum() == 0 ? whole[0].doubleValue()
                : value[0].doubleValue() / value[1].doubleValue());
    }

    /**
     * One key's requests at once: the stock taken, the crafts' outputs in and the crafted amount out (the
     * state's lowest point and final amount are the tree's), or the rest emitted or missing.
     */
    private static void applyNode(VmPass pass, int node, BigSimState inv, BigCalculation calc) throws BranchFailure {
        AEKey key = pass.dag().nodes().keys()[node];
        VmTable table = pass.table();
        if (table.taken()[node].signum() > 0) {
            inv.extract(key, table.taken()[node], true);
        }
        BigInteger rest = table.rest()[node];
        if (pass.expanded().get(node)) {
            insertOutputs(pass, node, inv);
            inv.extract(key, rest, true);
        } else if (rest.signum() > 0 && pass.dag().nodes().is(node, DagNodes.EMIT)) {
            inv.emitItems(key, rest);
        } else if (rest.signum() > 0) {
            calc.unsatisfied(key, rest);
        }
    }

    private static void insertOutputs(VmPass pass, int node, BigSimState inv) {
        DagOutputs outputs = pass.dag().outputs();
        BigInteger crafts = pass.table().crafts()[node];
        for (int entry = outputs.from(node); entry < outputs.to(node); entry++) {
            inv.insert(outputs.keys()[entry], crafts.multiply(BigInteger.valueOf(outputs.amounts()[entry])), true);
        }
    }

    /** The node's trace: its DAG when it qualifies here (no pattern of it touches a key above), else NONE. */
    static VmTrace resolve(BigNode node, AEKey what) {
        boolean primary = what.equals(node.parentInput().getPossibleInputs()[0].what());
        CompiledDag dag = primary ? node.calc().dags().root(what) : null;
        if (dag == null || !dag.is(CompiledDag.DISTINCT) || touchesAbove(dag, node)) {
            return VmTrace.NONE;
        }
        return new VmTrace(dag, 0, new BitSet());
    }

    /** AE2's {@code notRecursive}: no pattern of the DAG makes or takes the key of a node above. */
    private static boolean touchesAbove(CompiledDag dag, BigNode node) {
        for (BigNode above = node.parentNode(); above != null; above = above.parentNode()) {
            if (dag.touches(above.what())) {
                return true;
            }
        }
        return false;
    }
}
