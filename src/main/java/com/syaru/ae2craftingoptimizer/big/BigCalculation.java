package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import java.math.BigInteger;
import java.util.List;
import net.minecraft.world.level.Level;

/**
 * {@code CraftingCalculation} with exact amounts. The same tree is reused for every attempt, as in
 * AE2 (including the {@code possible} flags of multi-branch nodes); missing items are only recorded
 * by the final simulated attempt. Planner policies of other mods (contract 4, {@link AcoPlannerSession})
 * may split the demand of the outputs they control between that output's patterns.
 *
 * <p>A plan is made by the first engine that can: the compiled DAG VM where the tree is deterministic (AE2's plan,
 * exactly), else AE2's tree itself within {@link #TREE_STEPS} steps over all its attempts, else ACO's recipe VM
 * ({@link RecipeVm}), which plans the whole recipe graph (several patterns, cycles, byproducts, catalysts) in a bounded
 * number of passes; the tree takes the full budget only where the recipe VM cannot compile the graph, and with planner
 * policies, which only the tree honours. AE2's own calculation is never asked to take over.</p>
 */
public final class BigCalculation {
    /** Plans that qualify run on the compiled DAG VM (whole plans and subtrees). */
    public static final int DAG_VM = 1;
    /** Branches of keys with several patterns that qualify craft by galloping batches. */
    public static final int GALLOP = 2;
    /** Every engine that plans exactly as AE2's tree (the reference fixtures compare the tree against). */
    public static final int ALL_ENGINES = DAG_VM | GALLOP;
    /** A tree AE2's planner cannot finish within {@link #TREE_STEPS} steps is planned on the recipe VM. */
    public static final int RECIPE_VM = 4;
    /** The recipe VM plans without the tree trying first (fixtures of the recipe VM). */
    public static final int RECIPE_FIRST = 8;
    /** The engines a calculation uses unless told otherwise. */
    public static final int DEFAULT_ENGINES = ALL_ENGINES | RECIPE_VM;
    /** Steps the tree may take over all its attempts before the recipe VM plans instead. */
    public static final long TREE_STEPS = 400_000;
    private static final BigInteger EIGHT = BigInteger.valueOf(8);
    private final DagSource dags;
    private final BigStock network;
    private final BigNode tree;
    private PolicySessions policies = new PolicySessions(List.of());
    private Attempt attempt;
    private int engines = DEFAULT_ENGINES;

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
        again.policies = policies;
        again.engines = engines;
        return again;
    }

    /**
     * Chooses the engines ({@link #DAG_VM}, {@link #GALLOP}, {@link #RECIPE_VM}); 0 plans with the tree planner alone,
     * AE2's own algorithm step for step (the reference the engines are checked against).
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
        this.policies = new PolicySessions(opened);
    }

    boolean hasPolicies() {
        return policies.any();
    }

    /** The planner policies' sessions of this calculation (contract 4). */
    PolicySessions policies() {
        return policies;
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
     * binary search, else a simulation of the full amount. The tree's attempts share {@code budget} steps; an
     * interrupted planner thread ends the plan as {@link BigPlan#CANCELLED}, never as too complex. A question the server
     * thread has not answered yet ends the plan as {@link BigPlan#STALE} with {@link #missed} set.
     */
    public BigPlan run(BigInteger amount, boolean craftLess, long budget) {
        try {
            BigPlan compiled = compiled(amount, craftLess);
            return compiled != null ? compiled : planned(amount, craftLess, budget);
        } catch (WorldMiss miss) {
            return BigPlan.stale(tree.what(), amount);
        }
    }

    /** The tree's plan within {@link #TREE_STEPS}, else the recipe VM's, else the tree's within the whole budget. */
    private BigPlan planned(BigInteger amount, boolean craftLess, long budget) {
        if (!uses(RECIPE_VM) || hasPolicies()) {
            return tree(amount, craftLess, budget);
        }
        BigPlan quick = uses(RECIPE_FIRST) ? null : tree(amount, craftLess, Math.min(budget, TREE_STEPS));
        BigPlan plan = finished(quick) ? quick : RecipeVm.plan(this, network, amount, craftLess);
        return plan != null ? plan : tree(amount, craftLess, budget);
    }

    private static boolean finished(BigPlan quick) {
        return quick != null && !quick.is(BigPlan.TOO_COMPLEX);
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
            BigPlan less = full == null && craftLess ? craftLess(amount) : null;
            BigPlan found = full != null ? full : less;
            return found != null ? found : attempt(true, amount, attempt.guard().left());
        } catch (TooComplex e) {
            return abandoned(e, amount);
        }
    }

    /** The plan of an attempt that did not end: cancelled with its order, or over budget. */
    private BigPlan abandoned(TooComplex reason, BigInteger amount) {
        return reason.cancelled() ? BigPlan.cancelled(tree.what(), amount) : BigPlan.tooComplex(tree.what(), amount);
    }

    /** AE2's binary search, each attempt within the steps the attempts before it left. */
    private BigPlan craftLess(BigInteger amount) throws TooComplex {
        BigInteger success = BigInteger.ZERO;
        BigPlan plan = null;
        for (int bit = amount.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            BigPlan found = test.compareTo(amount) < 0 ? attempt(false, test, attempt.guard().left()) : null;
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
