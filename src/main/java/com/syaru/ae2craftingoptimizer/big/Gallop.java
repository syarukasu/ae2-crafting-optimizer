package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * Galloping batches for one branch of a key with several patterns. AE2 tries such a branch one craft at a
 * time; when the branch's sub-DAG makes that exactly linear, a batch of {@code k} crafts leaves the state,
 * the tree, the crafts and the bytes exactly as {@code k} single crafts would, and a failing batch of
 * {@code k} means some {@code m < k} single crafts succeed. The branch first crafts once as AE2 does; then
 * batches double while they succeed and halve down to 1 after a failure, finding the same number of
 * crafts in logarithmically many requests.
 *
 * <p>Linear means: every crafted key below crafts on every request (no stock of it, one craft makes one
 * request unit, so no surplus), so the first craft builds every tree node a later craft would; every key
 * is requested in one template amount and no substitute is in stock, so stock is taken the same way
 * however the crafts are split; byte terms are whole, so AE2's double sum does not depend on the split. A
 * batch that would note an amount beyond a long, or carry the byte sum past 2^53, is dropped and the
 * branch goes on one craft at a time.</p>
 */
final class Gallop {
    private static final BigInteger FAILED = BigInteger.valueOf(-1);
    private static final BigInteger STOPPED = BigInteger.valueOf(-2);
    private static final double EXACT_LIMIT = 0x1p53;
    private static final double SATURATED = 0x1p63;

    private Gallop() {
    }

    /** One branch of a node: the state it crafts in, its process and the node's key. */
    record Branch(BigSimState inv, BigProcess process, AEKey what) {
    }

    /** Whether the branch may gallop (decided on the state before its first craft). */
    static boolean safe(Branch branch) {
        BigCalculation calc = branch.process().calc();
        CompiledDag dag = dag(branch, calc);
        if (dag == null || touchesAbove(dag, branch.process().parentNode())) {
            return false;
        }
        VmStateStock stock = new VmStateStock(branch.inv(), dag.nodes(), calc.level());
        return noSurplus(dag, stock) && noAlternate(dag, stock);
    }

    /** The branch's DAG when galloping is on and it is linear, else null. */
    private static CompiledDag dag(Branch branch, BigCalculation calc) {
        boolean allowed = calc.uses(BigCalculation.GALLOP) && !calc.hasPolicies() && !branch.process().limitsQuantity();
        CompiledDag dag = allowed ? calc.dags().process(branch.what(), branch.process().details) : null;
        int linear = CompiledDag.DISTINCT | CompiledDag.UNIFORM | CompiledDag.INTEGRAL;
        return dag != null && dag.is(linear) ? dag : null;
    }

    /** AE2's {@code notRecursive}: no pattern of the branch makes or takes the key of a node above. */
    private static boolean touchesAbove(CompiledDag dag, BigNode owner) {
        for (BigNode above = owner.parentNode(); above != null; above = above.parentNode()) {
            if (dag.touches(above.what())) {
                return true;
            }
        }
        return false;
    }

    private static boolean noSurplus(CompiledDag dag, VmStock stock) {
        DagNodes nodes = dag.nodes();
        for (int node = 1; node < dag.size(); node++) {
            boolean surplus = nodes.out()[node] != nodes.template()[node]
                    || stock.available(node).compareTo(BigInteger.valueOf(nodes.template()[node])) >= 0;
            if (nodes.is(node, DagNodes.CRAFT) && surplus) {
                return false;
            }
        }
        return true;
    }

    private static boolean noAlternate(CompiledDag dag, VmStock stock) {
        DagEdges edges = dag.edges();
        for (int edge = 0; edge < edges.size(); edge++) {
            if (stock.alternate(edges.target()[edge], edge, edges.input()[edge])) {
                return false;
            }
        }
        return true;
    }

    /** Crafts the rest of {@code total} after the branch's first single craft, by galloping batches. */
    static BigInteger run(Branch branch, BigInteger total) throws TooComplex {
        BigInteger per = branch.process().outputCount(branch.what());
        BigInteger step = BigInteger.TWO;
        BigInteger left = total;
        while (branch.process().possible && left.signum() > 0) {
            BigInteger crafts = step.min(VmTable.ceilDiv(left, per));
            BigInteger after = batch(branch, left, crafts);
            if (after == STOPPED) {
                return left;
            }
            if (after == FAILED) {
                return descend(branch, left, crafts);
            }
            left = after;
            step = step.shiftLeft(1);
        }
        return left;
    }

    /** After {@code failed} crafts failed: the largest number below it that succeeds, bit by bit. */
    private static BigInteger descend(Branch branch, BigInteger total, BigInteger failed) throws TooComplex {
        BigInteger left = total;
        int top = failed.subtract(BigInteger.ONE).bitLength() - 1;
        for (int bit = top; bit >= 0 && branch.process().possible && left.signum() > 0; bit--) {
            BigInteger after = batch(branch, left, BigInteger.ONE.shiftLeft(bit));
            if (after == STOPPED) {
                return left;
            }
            left = after == FAILED ? left : after;
        }
        return left;
    }

    /**
     * One batch in a child state: the total left, {@link #FAILED}, or {@link #STOPPED} (go on one by one).
     * What goes missing in the batch is kept apart until the batch is committed.
     */
    private static BigInteger batch(Branch branch, BigInteger total, BigInteger crafts) throws TooComplex {
        BigCalculation calc = branch.process().calc();
        Guard guard = calc.guard();
        boolean wide = guard.wide();
        BigCounter missing = new BigCounter();
        BigCounter before = calc.recordMissing(missing);
        BigSimState child = branch.inv().child();
        try {
            branch.process().request(child, crafts);
        } catch (BranchFailure failure) {
            guard.restoreWide(wide);
            return FAILED;
        } finally {
            calc.recordMissing(before);
        }
        if (!wide && guard.wide() || !exactBytes(branch.inv(), child)) {
            guard.restoreWide(wide);
            return STOPPED;
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : missing.entries()) {
            before.add(entry.getKey(), entry.getValue());
        }
        return commit(branch, child, total);
    }

    private static BigInteger commit(Branch branch, BigSimState child, BigInteger total) {
        BigInteger available = child.extract(branch.what(), total, true);
        if (available.signum() == 0) {
            branch.process().possible = false;
            return total;
        }
        child.applyDiff(branch.inv());
        PlannerStats.BATCHES.increment();
        return total.subtract(available);
    }

    /** AE2's double byte sum stays exact (or already saturated) whatever the split of the crafts. */
    private static boolean exactBytes(BigSimState inv, BigSimState child) {
        double before = inv.bytes().ae();
        double added = child.bytes().ae();
        if (before >= SATURATED) {
            return true;
        }
        return whole(before) && whole(added) && before + added <= EXACT_LIMIT;
    }

    static boolean whole(double value) {
        return Double.compare(value, Math.rint(value)) == 0;
    }
}
