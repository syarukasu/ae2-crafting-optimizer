package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;

/** A confirm menu's order beyond AE2's int (server): what and how many, its planning, then its plan. */
public final class BigConfirm {
    private final AEKey what;
    private final BigInteger amount;
    private CompletableFuture<BigPlan> pending;
    private BigPlan plan;

    public BigConfirm(AEKey what, BigInteger amount) {
        this.what = what;
        this.amount = amount;
    }

    public AEKey what() {
        return what;
    }

    public BigInteger amount() {
        return amount;
    }

    /** The finished plan, or null while planning or after a failure. */
    public BigPlan plan() {
        return plan;
    }

    CompletableFuture<BigPlan> pending() {
        return pending;
    }

    void planning(CompletableFuture<BigPlan> calculation) {
        cancel();
        pending = calculation;
    }

    void planned(BigPlan result) {
        pending = null;
        plan = result;
    }

    /** Stops the planning, if any, and forgets the plan. */
    void cancel() {
        if (pending != null) {
            pending.cancel(true);
            pending = null;
        }
        plan = null;
    }
}
