package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Direct builder for emitting {@link UnifiedPlan} straight from a BigInteger planner (ACO's exact port of
 * AE2's planner) without converting through AE2 {@code KeyCounter} or {@code long} window slices.
 */
public final class UnifiedPlanBuilder {

    private final int targetKeyId;
    private final BigInteger requestedAmount;
    private final PlanTables tables = new PlanTables(new BigCountTable(), new BigCountTable(), new BigCountTable(),
            new BigCountTable());
    private final List<PlannedTask> tasks;

    /**
     * Starts building a plan for {@code requestedAmount} of {@code targetKeyId}.
     *
     * @param targetKeyId dense target key ID
     * @param requestedAmount positive target quantity up to {@code 10^1024}
     */
    public UnifiedPlanBuilder(final int targetKeyId, final BigInteger requestedAmount) {
        this.targetKeyId = targetKeyId;
        this.requestedAmount = AmountMath.requirePositiveWithinLimit(
                requestedAmount, "requestedAmount");
        this.tasks = new ArrayList<>();
    }

    public UnifiedPlanBuilder addExtracted(final int keyId, final BigInteger amount) {
        this.tables.extracted().addBig(keyId, amount);
        return this;
    }

    public UnifiedPlanBuilder addMissing(final int keyId, final BigInteger amount) {
        this.tables.missing().addBig(keyId, amount);
        return this;
    }

    public UnifiedPlanBuilder addByproduct(final int keyId, final BigInteger amount) {
        this.tables.byproducts().addBig(keyId, amount);
        return this;
    }

    /** Adds what a level emitter makes for the plan, awaited by its job (AE2's {@code emittedItems}). */
    public UnifiedPlanBuilder addEmitted(final int keyId, final BigInteger amount) {
        this.tables.emitted().addBig(keyId, amount);
        return this;
    }

    public UnifiedPlanBuilder addTask(final int patternId, final BigInteger executions) {
        return addTask(patternId, executions, null);
    }

    /** Adds a task whose slots take what {@code takes} says ({@link PlannedTask#takes}, null: as AE2's CPU chooses). */
    public UnifiedPlanBuilder addTask(final int patternId, final BigInteger executions, final SlotTakes takes) {
        this.tasks.add(new PlannedTask(patternId, executions, takes));
        return this;
    }

    /**
     * Finalizes the immutable {@link UnifiedPlan}.
     *
     * @param bytesRequired total crafting storage bytes computed by VM
     * @param simulationOnly whether planning ended incomplete
     * @return immutable unified plan
     */
    public UnifiedPlan build(final BigInteger bytesRequired, final boolean simulationOnly) {
        final boolean incomplete = simulationOnly || this.tables.missing().nonZeroCount() > 0;
        final PlanHeader header = new PlanHeader(
                this.targetKeyId, this.requestedAmount, bytesRequired, incomplete);
        return new UnifiedPlan(header, this.tables, this.tasks);
    }
}
