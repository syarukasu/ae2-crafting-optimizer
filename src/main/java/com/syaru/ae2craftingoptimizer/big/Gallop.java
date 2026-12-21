package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * Galloping batches for one branch of a key with several patterns. AE2 tries such a branch one craft at a
 * time; when the branch's sub-DAG is deterministic, a batch of {@code k} crafts takes, makes, emits and
 * lacks exactly what {@code k} single crafts would (per key, stock and surplus form one pool and AE2 crafts
 * only what it lacks, however the demand is split), and a failing batch of {@code k} means some
 * {@code m < k} single crafts succeed. The branch first crafts once as AE2 does; then batches double while
 * they succeed and halve down to 1 after a failure, finding the same number of crafts in logarithmically
 * many requests.
 *
 * <p>Deterministic means: one pattern per key below, every key requested in one template amount, no
 * substitute in stock, and no family shared by two keys the branch makes. A batch that would note an
 * amount beyond a long where single crafts would not is dropped and the branch goes on one craft at a
 * time. Only AE2's cosmetic counts may differ from single crafts: the tree nodes and the order of the
 * double byte sum.</p>
 */
final class Gallop {
    private static final BigInteger FAILED = BigInteger.valueOf(-1);
    private static final BigInteger STOPPED = BigInteger.valueOf(-2);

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
        return noAlternate(dag, new VmStateStock(branch.inv(), dag.nodes(), calc.world()));
    }

    /** The branch's DAG when galloping is on and it is deterministic, else null. */
    private static CompiledDag dag(Branch branch, BigCalculation calc) {
        boolean allowed = calc.uses(BigCalculation.GALLOP) && !calc.hasPolicies() && !branch.process().limitsQuantity();
        CompiledDag dag = allowed ? calc.dags().process(branch.what(), branch.process().details) : null;
        int linear = CompiledDag.DISTINCT | CompiledDag.UNIFORM;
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
        if (!wide && guard.wide()) {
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
}
