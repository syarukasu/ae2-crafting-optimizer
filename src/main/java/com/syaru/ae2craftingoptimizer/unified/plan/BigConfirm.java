package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * A confirm menu's order beyond AE2's int (server): what and how many, its planning, then its plan. A finished plan that
 * takes more of a key than the network gives the menu's player ({@link UsedStockCheck}) is planned again with that key
 * capped, at most {@link NormalPlanFuture#MAX_REPLANS} times, as a normal order is, before it counts as planned.
 */
public final class BigConfirm {
    private final AEKey what;
    private final BigInteger amount;
    private final Object2LongOpenHashMap<AEKey> caps = new Object2LongOpenHashMap<>();
    private CompletableFuture<BigPlan> pending;
    private BigPlan plan;
    private int replans;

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

    /** A new planning of the order, on a fresh snapshot with no caps. */
    void planning(CompletableFuture<BigPlan> calculation) {
        cancel();
        caps.clear();
        replans = 0;
        pending = calculation;
    }

    /**
     * Whether finished {@code result} is planned again ({@code replan}, with the caps so far) because the network gives
     * less of a key than it takes ({@code shortfall}): not for a plan that is not known, past the bound, or with nothing
     * short. While it is, the order is still planning.
     */
    boolean replans(BigPlan result, Object2LongMap<AEKey> shortfall,
            Function<Object2LongMap<AEKey>, CompletableFuture<BigPlan>> replan) {
        if (result == null || !result.known() || replans >= NormalPlanFuture.MAX_REPLANS || shortfall.isEmpty()) {
            return false;
        }
        UsedStockCheck.merge(caps, shortfall);
        replans++;
        PlanFailures.replanned(result, shortfall.size(), replans);
        pending = replan.apply(new Object2LongOpenHashMap<>(caps));
        return true;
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

    /** AE2's craft confirm menu, which ACO lets plan and start an order beyond AE2's int. */
    public interface Menu {
        /** Plans {@code order} in this menu (server) in place of AE2's own job. */
        void aco$begin(BigConfirm order);
    }
}
