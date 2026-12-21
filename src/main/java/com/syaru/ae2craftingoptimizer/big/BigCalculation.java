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
    /** Plans that qualify run on the compiled DAG VM (whole plans and subtrees). */
    public static final int DAG_VM = 1;
    /** Branches of keys with several patterns that qualify craft by galloping batches. */
    public static final int GALLOP = 2;
    /** Every engine (the default). */
    public static final int ALL_ENGINES = DAG_VM | GALLOP;
    private static final BigInteger EIGHT = BigInteger.valueOf(8);
    private final DagSource dags;
    private final BigStock network;
    private final BigNode tree;
    private List<AcoPlannerSession> sessions = List.of();
    private Attempt attempt;
    private int engines = ALL_ENGINES;

    /**
     * A calculation of {@code output} on {@code network}, made on the thread that may ask {@code service} and its
     * patterns (the server thread): what the planner will ask of them is asked now ({@link PlanWorld}).
     */
    public BigCalculation(ICraftingService service, Level level, BigStock network, AEKey output) {
        this(PlanWorld.of(service, level, network, output), network, output);
    }

    private BigCalculation(PlanWorld world, BigStock network, AEKey output) {
        this.dags = new DagSource(world);
        this.network = network;
        this.tree = new BigNode(this, new GenericStack(output, 1), null, null);
    }

    /** Whether the last {@link #run} ended on a question the server thread had not answered yet. */
    public boolean missed() {
        return dags.world().missed();
    }

    /**
     * The calculation again from the start after {@link #missed} (server thread): the question answered, the same stock,
     * world, policy sessions and engines.
     */
    public BigCalculation retry() {
        dags.world().answerMissed();
        BigCalculation again = new BigCalculation(dags.world(), network, tree.what());
        again.sessions = sessions;
        again.engines = engines;
        return again;
    }

    /**
     * Chooses the engines ({@link #DAG_VM}, {@link #GALLOP}); 0 plans with the tree planner alone, AE2's
     * own algorithm step for step (the reference the engines are checked against).
     */
    public BigCalculation engines(int mask) {
        this.engines = mask;
        return this;
    }

    boolean uses(int engine) {
        return (engines & engine) != 0;
    }

    ICraftingService service() {
        return dags.service();
    }

    PlanWorld world() {
        return dags.world();
    }

    DagSource dags() {
        return dags;
    }

    AEKey what() {
        return tree.what();
    }

    /** Attaches the planner sessions the registered policies opened for this calculation's grid and key. */
    public void attachPolicySessions(List<AcoPlannerSession> opened) {
        this.sessions = List.copyOf(opened);
    }

    boolean hasPolicies() {
        return !sessions.isEmpty();
    }

    /** Whether a planner session controls the output of a crafted node of {@code dag}. */
    boolean controlsAny(CompiledDag dag) {
        for (int node = 0; hasPolicies() && node < dag.size(); node++) {
            if (dag.nodes().is(node, DagNodes.CRAFT) && controls(dag.nodes().keys()[node])) {
                return true;
            }
        }
        return false;
    }

    private boolean controls(AEKey key) {
        for (AcoPlannerSession session : sessions) {
            if (session.isControlledOutput(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Records what goes missing in {@code into} from now on and returns the counter recorded in so far
     * (a galloping batch that may be dropped keeps its missing items apart until it is committed).
     */
    BigCounter recordMissing(BigCounter into) {
        BigCounter before = attempt.missing();
        attempt = new Attempt(attempt.guard(), attempt.simulate(), into);
        return before;
    }

    /** Whether the current attempt is a simulation (missing items are recorded, not failing). */
    boolean simulating() {
        return attempt.simulate();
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
     * binary search, else a simulation of the full amount. Each attempt may take {@code budget} steps; an
     * interrupted planner thread ends the plan as {@link BigPlan#CANCELLED}, never as too complex. A question the server
     * thread has not answered yet ends the plan as {@link BigPlan#STALE} with {@link #missed} set.
     */
    public BigPlan run(BigInteger amount, boolean craftLess, long budget) {
        try {
            BigPlan compiled = compiled(amount, craftLess);
            return compiled != null ? compiled : tree(amount, craftLess, budget);
        } catch (WorldMiss miss) {
            return BigPlan.stale(tree.what(), amount);
        }
    }

    /** A stale subset snapshot's mark, or the plan of the DAG VM, or null for the tree planner. */
    private BigPlan compiled(BigInteger amount, boolean craftLess) {
        if (network.stale(service())) {
            return BigPlan.stale(tree.what(), amount);
        }
        return uses(DAG_VM) ? RootVm.plan(this, network, amount, craftLess) : null;
    }

    private BigPlan tree(BigInteger amount, boolean craftLess, long budget) {
        try {
            BigPlan full = attempt(false, amount, budget);
            BigPlan less = full == null && craftLess ? craftLess(amount, budget) : null;
            BigPlan found = full != null ? full : less;
            return found != null ? found : attempt(true, amount, budget);
        } catch (TooComplex e) {
            return abandoned(e, amount);
        }
    }

    /** The plan of an attempt that did not end: cancelled with its order, or over budget. */
    private BigPlan abandoned(TooComplex reason, BigInteger amount) {
        return reason.cancelled() ? BigPlan.cancelled(tree.what(), amount) : BigPlan.tooComplex(tree.what(), amount);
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
        inv.bytes().addPlain(attempt.guard().mul(tree.nodeCount(), EIGHT));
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
