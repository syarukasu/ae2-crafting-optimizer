package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.util.Objects;

/** The item tables of a {@link UnifiedPlan}: what it takes from the network, misses and leaves over. */
public final class PlanTables {
    private final BigCountTable extracted;
    private final BigCountTable missing;
    private final BigCountTable byproducts;

    /**
     * Groups the three tables.
     *
     * @param extracted items to pull from network storage at job submission
     * @param missing missing items (the plan is incomplete if any)
     * @param byproducts excess produced outputs
     */
    public PlanTables(final BigCountTable extracted, final BigCountTable missing, final BigCountTable byproducts) {
        this.extracted = Objects.requireNonNull(extracted, "extracted");
        this.missing = Objects.requireNonNull(missing, "missing");
        this.byproducts = Objects.requireNonNull(byproducts, "byproducts");
    }

    public BigCountTable extracted() {
        return this.extracted;
    }

    public BigCountTable missing() {
        return this.missing;
    }

    public BigCountTable byproducts() {
        return this.byproducts;
    }
}
