package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

/** Per-plan immutable thread-safe session opened on the server thread before off-thread planning. */
public interface AcoPlannerSession {

    boolean blocksAggregate(Object pattern);

    boolean isControlledOutput(Object outputKey);

    Optional<AcoDistributionPlan> distributeDemand(
            Object outputKey,
            BigInteger demand,
            List<Object> candidatePatterns,
            StockReader availableStockReader);

    @FunctionalInterface
    interface StockReader {
        BigInteger availableExact(Object key);
    }
}
