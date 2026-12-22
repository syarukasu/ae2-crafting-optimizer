package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * A whole calculation on the DAG VM, attempt for attempt as {@link BigCalculation#run}: the full amount,
 * else (with {@code craftLess}) AE2's binary search, else a simulation of the full amount. Each attempt is
 * one pass, in longs while every amount fits, else exact. Where a pass cannot plan exactly (a substitute
 * in stock, ...) the result is null and the tree planner runs instead.
 */
final class RootVm {
    private static final int FALLBACK = 0;
    private static final int SUCCESS = 1;
    private static final int FAILED = 2;
    private static final BigInteger NO_PLAN = BigInteger.valueOf(-1);

    private final VmRootStock stock;
    private final VmPass exact;
    private final VmLongPass fast;
    /** The amount {@link #exact} last planned in full, its tables still holding that plan; null when none does. */
    private BigInteger exactAt;

    private RootVm(CompiledDag dag, VmRootStock stock) {
        this.stock = stock;
        this.exact = new VmPass(dag, stock);
        this.fast = new VmLongPass(dag, stock);
    }

    /** The plan on the VM, or null when the calculation needs the tree planner. */
    static BigPlan plan(BigCalculation calc, BigStock network, BigInteger amount, boolean craftLess) {
        CompiledDag dag = calc.dags().root(calc.what());
        if (dag == null || calc.policies().controlsAny(dag)) {
            return null;
        }
        BigPlan plan = new RootVm(dag, new VmRootStock(dag, network, calc.world())).run(amount, craftLess);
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

    /** The binary search's plan, or null when one of its attempts could not be planned on the VM. */
    private BigPlan less(BigInteger found) {
        return found != NO_PLAN ? build(found, false) : null;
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
            return outcome(fast.missing());
        }
        if (result == VmLongPass.OVERFLOW && exact(amount)) {
            return outcome(VmTotals.missing(exact));
        }
        return FALLBACK;
    }

    private static int outcome(boolean missing) {
        return missing ? FAILED : SUCCESS;
    }

    /**
     * The plan of {@code amount}, from the exact pass: the pass an attempt beyond a long already ran for that amount is
     * used as it stands (its tables depend on the amount and the read-only stock alone), else the pass runs now.
     */
    private BigPlan build(BigInteger amount, boolean simulate) {
        boolean ready = amount.equals(exactAt) || exact(amount);
        return ready ? VmPlan.build(exact, stock, amount, simulate) : null;
    }

    /** Runs the exact pass for {@code amount}; whether it planned it in full. */
    private boolean exact(BigInteger amount) {
        boolean planned = exact.run(0, amount, 1, null);
        exactAt = planned ? amount : null;
        return planned;
    }
}
