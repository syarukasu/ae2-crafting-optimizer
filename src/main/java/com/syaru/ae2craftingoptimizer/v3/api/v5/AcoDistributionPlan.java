package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Demand allocation returned by {@link AcoPlannerSession#distributeDemand}. */
public final class AcoDistributionPlan {

    private final Map<Object, BigInteger> patternAllocations;
    private final boolean retainsMultiplePaths;

    public AcoDistributionPlan(
            final Map<Object, BigInteger> patternAllocations,
            final boolean retainsMultiplePaths) {
        final Map<Object, BigInteger> copy = new LinkedHashMap<>();
        if (patternAllocations != null) {
            for (final Map.Entry<Object, BigInteger> entry : patternAllocations.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue().signum() > 0) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        this.patternAllocations = Collections.unmodifiableMap(copy);
        this.retainsMultiplePaths = retainsMultiplePaths;
    }

    public Map<Object, BigInteger> patternAllocations() {
        return this.patternAllocations;
    }

    public boolean retainsMultiplePaths() {
        return this.retainsMultiplePaths;
    }

    public boolean isEmpty() {
        return this.patternAllocations.isEmpty();
    }
}
