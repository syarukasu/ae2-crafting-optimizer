package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.unified.returns.HeldStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * A confirm menu's order beyond AE2's int (server): what and how many, its planning, then its plan. A finished plan that
 * takes more of a key than the network gives the menu's player ({@link UsedStockCheck}) is planned again with that key
 * capped, at most {@link NormalPlanFuture#MAX_REPLANS} times, as a normal order is, before it counts as planned. One that is
 * planned again because it starts and its items moved has what is left of them held for it ({@link BigHolds}) until it
 * started or is over.
 */
public final class BigConfirm {
    private final AEKey what;
    private final BigInteger amount;
    private final Caps caps = new Caps();
    private CompletableFuture<BigPlan> pending;
    private BigPlan plan;
    /** What is held for the order while it starts, or null. */
    private HeldStock held;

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
        pending = calculation;
    }

    /** What is held for the order, or null. */
    HeldStock held() {
        return held;
    }

    /**
     * The planned order is to start, but the network gave {@code stock} less than its plan takes, {@code shortfall}: planned
     * again ({@code replan}, with the caps) on what it holds. Holds nothing, its plan as it was, when that throws.
     */
    void holding(HeldStock stock, Object2LongMap<AEKey> shortfall,
            Function<Object2LongMap<AEKey>, CompletableFuture<BigPlan>> replan) {
        caps.clear();
        held = stock;
        try {
            pending = replan.apply(caps.merged(shortfall));
        } catch (RuntimeException failed) {
            held = null;
            throw failed;
        }
        plan = null;
    }

    /** Gives back what is held for the order, if anything. */
    void release() {
        if (held != null) {
            held.giveBack();
            held = null;
        }
    }
    /**
     * Whether finished {@code result} is planned again ({@code replan}, with the caps so far) because the network gives
     * less of a key than it takes ({@code shortfall}): not for a plan that is not known, past the bound, or with nothing
     * short. While it is, the order is still planning.
     */
    boolean replans(BigPlan result, Object2LongMap<AEKey> shortfall,
            Function<Object2LongMap<AEKey>, CompletableFuture<BigPlan>> replan) {
        if (result == null || !result.known() || caps.rounds >= NormalPlanFuture.MAX_REPLANS || shortfall.isEmpty()) {
            return false;
        }
        caps.rounds++;
        PlanFailures.replanned(result, shortfall.size(), caps.rounds);
        pending = replan.apply(caps.merged(shortfall));
        return true;
    }

    void planned(BigPlan result) {
        pending = null;
        plan = result;
    }

    /** Stops the planning, if any, forgets the plan and gives back what is held. */
    void cancel() {
        if (pending != null) {
            pending.cancel(true);
            pending = null;
        }
        plan = null;
        release();
    }

    /** What the plannings of one order were found to get less of than they took, and how many followed the first. */
    private static final class Caps {
        private final Object2LongOpenHashMap<AEKey> most = new Object2LongOpenHashMap<>();
        private int rounds;

        void clear() {
            most.clear();
            rounds = 0;
        }

        /** The caps with {@code shortfall} among them, for the next planning to keep. */
        Object2LongMap<AEKey> merged(Object2LongMap<AEKey> shortfall) {
            UsedStockCheck.merge(most, shortfall);
            return new Object2LongOpenHashMap<>(most);
        }
    }

    /** AE2's craft confirm menu, which ACO lets plan and start an order beyond AE2's int. */
    public interface Menu {
        /** Plans {@code order} in this menu (server) in place of AE2's own job. */
        void aco$begin(BigConfirm order);
    }
}
