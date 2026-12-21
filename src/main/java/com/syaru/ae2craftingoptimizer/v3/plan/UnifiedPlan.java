package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.util.List;
import java.util.Objects;

/**
 * Unified {@code BigInteger}-native crafting plan emitted by the planner or the AE2 planner port directly.
 *
 * <p>Feeds straight into {@link com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob} without any {@code long}
 * clamping or parent/child window splitting.</p>
 */
public final class UnifiedPlan {
    private final PlanHeader header;
    private final PlanTables tables;
    private final List<PlannedTask> tasks;

    /**
     * Constructs a unified plan.
     *
     * @param header target and byte summary
     * @param tables extracted, missing and byproduct items
     * @param tasks ordered crafting tasks with exact BigInteger execution counts
     */
    public UnifiedPlan(final PlanHeader header, final PlanTables tables, final List<PlannedTask> tasks) {
        this.header = Objects.requireNonNull(header, "header");
        this.tables = Objects.requireNonNull(tables, "tables");
        this.tasks = List.copyOf(Objects.requireNonNull(tasks, "tasks"));
    }

    public PlanHeader header() {
        return this.header;
    }

    public BigCountTable extractedFromNetwork() {
        return this.tables.extracted();
    }

    public BigCountTable missing() {
        return this.tables.missing();
    }

    public BigCountTable byproducts() {
        return this.tables.byproducts();
    }

    /** What level emitters make for the plan (AE2's {@code emittedItems}): its job awaits them. */
    public BigCountTable emitted() {
        return this.tables.emitted();
    }

    public List<PlannedTask> tasks() {
        return this.tasks;
    }

    public boolean isComplete() {
        return !this.header.simulationOnly() && this.tables.missing().nonZeroCount() == 0;
    }
}
