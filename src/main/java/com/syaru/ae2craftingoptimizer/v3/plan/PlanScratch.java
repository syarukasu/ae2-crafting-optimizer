package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Mutable per-planning working state separated to keep {@link BigIntegerPlanner} stateless and small.
 */
final class PlanScratch {

    private final BigCountTable available;
    private final BigCountTable extracted;
    private final BigCountTable missing;
    private final BigCountTable byproducts;
    private final Map<Integer, BigInteger> patternExecutions;
    private final Set<Integer> activeKeys;

    PlanScratch(final BigCountTable networkSnapshot) {
        this.available = copyTable(networkSnapshot);
        this.extracted = new BigCountTable(networkSnapshot.capacity());
        this.missing = new BigCountTable();
        this.byproducts = new BigCountTable();
        this.patternExecutions = new LinkedHashMap<>();
        this.activeKeys = new HashSet<>();
    }

    BigCountTable available() {
        return this.available;
    }

    BigCountTable extracted() {
        return this.extracted;
    }

    BigCountTable missing() {
        return this.missing;
    }

    BigCountTable byproducts() {
        return this.byproducts;
    }

    Map<Integer, BigInteger> patternExecutions() {
        return this.patternExecutions;
    }

    Set<Integer> activeKeys() {
        return this.activeKeys;
    }

    private static BigCountTable copyTable(final BigCountTable source) {
        final BigCountTable copy = new BigCountTable(source.capacity());
        source.forEachNonZero(id -> copy.setExact(id, source.getBig(id)));
        return copy;
    }
}
