package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import java.util.List;

/**
 * Read-only pattern lookup port shared by the planner (or AE2-VM bridge) and batch executor.
 */
public interface PatternCatalog {

    /**
     * Resolves a pattern by dense ID.
     *
     * @param patternId dense pattern ID
     * @return immutable flattened pattern, or {@code null} if unknown
     */
    FlatPattern patternById(int patternId);

    /**
     * Returns patterns producing {@code keyId} in deterministic AE2 traversal order.
     *
     * @param keyId dense output key ID
     * @return ordered list of candidate patterns (never {@code null})
     */
    List<FlatPattern> patternsProducing(int keyId);
}
