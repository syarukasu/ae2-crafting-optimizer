package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import java.math.BigInteger;
import java.util.List;
import net.minecraft.world.level.Level;

/**
 * One crafting calculation with exact amounts, planned by ACO's single planner ({@link RecipeVm}): every pattern of
 * every key reachable from the output on one recipe graph, whatever it holds (several patterns, byproducts,
 * containers and catalysts, substitutes, templates that do not divide a craft, emitters and cycles). Planner policies
 * of other mods (contract 4, {@link AcoPlannerSession}) split the demand of the outputs they control between that
 * output's patterns. AE2's own calculation is never asked to take over, and no other planner runs before or after it.
 */
public final class BigCalculation {
    private final PlanWorld world;
    private final BigStock network;
    private final AEKey output;
    private PolicySessions policies = new PolicySessions(List.of());

    /**
     * A calculation of {@code output} on {@code network}, made on the thread that may ask {@code service} and its
     * patterns (the server thread): what the planner will ask of them is asked now ({@link PlanWorld}).
     */
    public BigCalculation(ICraftingService service, Level level, BigStock network, AEKey output) {
        this(PlanWorld.of(service, level, network, output), network, output);
    }

    private BigCalculation(PlanWorld world, BigStock network, AEKey output) {
        this.world = world;
        this.network = network;
        this.output = output;
    }

    /** Whether the last {@link #run} ended on a question the server thread had not answered yet. */
    public boolean missed() {
        return world.missed();
    }

    /**
     * The calculation again from the start after {@link #missed} (server thread): the question answered, the same stock,
     * world and policy sessions.
     */
    public BigCalculation retry() {
        world.answerMissed();
        BigCalculation again = new BigCalculation(world, network, output);
        again.policies = policies;
        return again;
    }

    PlanWorld world() {
        return world;
    }

    AEKey what() {
        return output;
    }

    /** Attaches the planner sessions the registered policies opened for this calculation's grid and key. */
    public void attachPolicySessions(List<AcoPlannerSession> opened) {
        this.policies = new PolicySessions(opened);
    }

    /** The planner policies' sessions of this calculation (contract 4). */
    PolicySessions policies() {
        return policies;
    }

    /**
     * The plan of {@code amount}: the full amount, else (with {@code craftLess}) the largest amount found by binary
     * search, else a simulation of the full amount with what is missing, within {@code budget} node visits
     * ({@link Guard}). An interrupted planner thread ends the plan as {@link BigPlan#CANCELLED}, never as too complex. A
     * question the server thread has not answered yet, or a subset snapshot taken under another provider generation,
     * ends the plan as {@link BigPlan#STALE} ({@link #missed} set for the first).
     */
    public BigPlan run(BigInteger amount, boolean craftLess, long budget) {
        if (network.stale(world.service())) {
            return BigPlan.stale(output, amount);
        }
        try {
            return RecipeVm.plan(this, network, amount, new RecipeVm.Ask(craftLess, budget));
        } catch (WorldMiss miss) {
            return BigPlan.stale(output, amount);
        }
    }
}
