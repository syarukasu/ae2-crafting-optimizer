package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import java.math.BigInteger;
import java.util.List;
import net.minecraft.world.level.Level;

/**
 * {@code CraftingCalculation} with exact amounts. The same tree is reused for every attempt, as in
 * AE2 (including the {@code possible} flags of multi-branch nodes); missing items are only recorded
 * by the final simulated attempt. Planner policies of other mods (contract 4, {@link AcoPlannerSession})
 * may split the demand of the outputs they control between that output's patterns.
 */
public final class BigCalculation {
    private static final BigInteger EIGHT = BigInteger.valueOf(8);
    private final ICraftingService service;
    private final Level level;
    private final BigStock network;
    private final BigNode tree;
    private List<AcoPlannerSession> sessions = List.of();
    private Attempt attempt;

    public BigCalculation(ICraftingService service, Level level, BigStock network, AEKey output) {
        this.service = service;
        this.level = level;
        this.network = network;
        this.tree = new BigNode(this, new GenericStack(output, 1), null, null);
    }

    ICraftingService service() {
        return service;
    }

    Level level() {
        return level;
    }

    /** Attaches the planner sessions the registered policies opened for this calculation's grid and key. */
    public void attachPolicySessions(List<AcoPlannerSession> opened) {
        this.sessions = List.copyOf(opened);
    }

    boolean hasPolicies() {
        return !sessions.isEmpty();
    }

    /**
     * How the first session that controls {@code what} splits {@code demand} of it between the
     * {@code candidates} patterns (output amounts by pattern), or null when no session controls it.
     */
    AcoDistributionPlan distribution(AEKey what, BigInteger demand, List<Object> candidates,
            AcoPlannerSession.StockReader stock) {
        for (AcoPlannerSession session : sessions) {
            AcoDistributionPlan plan = session.isControlledOutput(what)
                    ? session.distributeDemand(what, demand, candidates, stock).orElse(null) : null;
            if (plan != null && !plan.isEmpty()) {
                return plan;
            }
        }
        return null;
    }

    Guard guard() {
        return attempt.guard();
    }

    /** What a node could not get: missing in a simulation, otherwise the branch fails. */
    void unsatisfied(AEKey what, BigInteger amount) throws BranchFailure {
        if (!attempt.simulate()) {
            throw BranchFailure.INSTANCE;
        }
        attempt.missing().add(what, amount);
    }

    /**
     * AE2's strategy: the full amount, else (with {@code craftLess}) the largest amount found by
     * binary search, else a simulation of the full amount. Each attempt may take {@code budget} steps.
     */
    public BigPlan run(BigInteger amount, boolean craftLess, long budget) {
        try {
            BigPlan full = attempt(false, amount, budget);
            BigPlan less = full == null && craftLess ? craftLess(amount, budget) : null;
            BigPlan found = full != null ? full : less;
            return found != null ? found : attempt(true, amount, budget);
        } catch (TooComplex e) {
            return BigPlan.tooComplex(tree.what(), amount);
        }
    }

    private BigPlan craftLess(BigInteger amount, long budget) throws TooComplex {
        BigInteger success = BigInteger.ZERO;
        BigPlan plan = null;
        for (int bit = amount.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            BigPlan found = test.compareTo(amount) < 0 ? attempt(false, test, budget) : null;
            if (found != null) {
                success = test;
                plan = found;
            }
        }
        return plan;
    }

    private BigPlan attempt(boolean simulate, BigInteger amount, long budget) throws TooComplex {
        attempt = new Attempt(new Guard(budget), simulate, new BigCounter());
        attempt.guard().note(amount);
        BigSimState inv = network.child();
        inv.ignore(tree.what());
        try {
            tree.request(inv, amount, null);
        } catch (BranchFailure failure) {
            return null;
        }
        inv.bytes().addPlain(attempt.guard().mul(BigInteger.valueOf(tree.nodeCount()), EIGHT));
        return plan(inv, amount, simulate);
    }

    private BigPlan plan(BigSimState inv, BigInteger amount, boolean simulate) {
        BigInteger exact = inv.bytes().exact();
        boolean safe = longSafe(inv, exact);
        long ae2 = inv.bytes().ae2();
        BigInteger bytes = safe ? BigInteger.valueOf(ae2) : exact;
        int flags = (simulate ? BigPlan.SIMULATION : 0) | (tree.hasMultiplePaths() ? BigPlan.MULTIPLE_PATHS : 0)
                | (safe ? BigPlan.LONG_SAFE : 0);
        BigPlan.Items items = new BigPlan.Items(inv.required(), inv.emitted(), attempt.missing(), inv.crafts(),
                tree.needs(inv.crafts()));
        return new BigPlan(tree.what(), amount, bytes, ae2, flags, items);
    }

    private boolean longSafe(BigSimState inv, BigInteger bytes) {
        return !attempt.guard().wide() && !inv.wide() && !attempt.missing().wide() && !Guard.outside(bytes);
    }

    private record Attempt(Guard guard, boolean simulate, BigCounter missing) {
    }
}
