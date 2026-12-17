package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * A whole calculation on the DAG VM, attempt for attempt as {@link BigCalculation#run}: the full amount,
 * else (with {@code craftLess}) AE2's binary search, else a simulation of the full amount. Each attempt is
 * one pass, in longs while every amount fits, else exact. AE2's tree keeps the nodes of every earlier
 * attempt, failed ones included; a plan found after failed attempts is the VM's only when those attempts
 * crafted the same keys (and so built the same tree). Any doubt gives null: the tree planner runs instead.
 */
final class RootVm {
    private static final int FALLBACK = 0;
    private static final int SUCCESS = 1;
    private static final int FAILED = 2;
    private static final BigInteger NO_PLAN = BigInteger.valueOf(-1);

    private final VmRootStock stock;
    private final VmPass exact;
    private final VmLongPass fast;
    private final BitSet union = new BitSet();
    private boolean sameTree;

    private RootVm(CompiledDag dag, VmRootStock stock) {
        this.stock = stock;
        this.exact = new VmPass(dag, stock);
        this.fast = new VmLongPass(dag, stock);
    }

    /** The plan on the VM, or null when the calculation needs the tree planner. */
    static BigPlan plan(BigCalculation calc, BigStock network, BigInteger amount, boolean craftLess) {
        CompiledDag dag = calc.dags().root(calc.what());
        if (dag == null || calc.controlsAny(dag)) {
            return null;
        }
        BigPlan plan = new RootVm(dag, new VmRootStock(dag, network, calc.level())).run(amount, craftLess);
        if (plan != null) {
            PlannerStats.PLANS.increment();
        }
        return plan;
    }

    private BigPlan run(BigInteger amount, boolean craftLess) {
        int full = probe(amount);
        if (full != FAILED) {
            return full == SUCCESS ? build(amount, false) : null;
        }
        BigInteger less = craftLess ? search(amount) : null;
        return less == null ? build(amount, true) : less(less);
    }

    /** The binary search's plan, when it was found exactly on the tree every earlier attempt built. */
    private BigPlan less(BigInteger found) {
        return found != NO_PLAN && sameTree ? build(found, false) : null;
    }

    private BigInteger search(BigInteger amount) {
        BigInteger success = BigInteger.ZERO;
        BigInteger found = null;
        for (int bit = amount.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            int result = test.compareTo(amount) < 0 ? probe(test) : FAILED;
            if (result == FALLBACK) {
                return NO_PLAN;
            }
            if (result == SUCCESS) {
                success = test;
                found = test;
            }
        }
        return found;
    }

    /** One attempt: whether it succeeds (nothing missing), fails, or cannot be planned exactly. */
    private int probe(BigInteger amount) {
        int result = amount.bitLength() < Long.SIZE ? fast.run(amount.longValue()) : VmLongPass.OVERFLOW;
        if (result == VmLongPass.EXACT) {
            return record(fast.expanded(), fast.missing());
        }
        if (result == VmLongPass.OVERFLOW && exact.run(0, amount, 1, null)) {
            return record(exact.expanded(), VmTotals.missing(exact));
        }
        return FALLBACK;
    }

    /** Adds an attempt's crafted keys to the tree so far; a success checks it built nothing more. */
    private int record(BitSet crafted, boolean missing) {
        if (!missing) {
            BitSet before = (BitSet) union.clone();
            before.andNot(crafted);
            sameTree = before.isEmpty();
        }
        union.or(crafted);
        return missing ? FAILED : SUCCESS;
    }

    private BigPlan build(BigInteger amount, boolean simulate) {
        return exact.run(0, amount, 1, null) ? VmPlan.build(exact, stock, amount, simulate) : null;
    }
}
