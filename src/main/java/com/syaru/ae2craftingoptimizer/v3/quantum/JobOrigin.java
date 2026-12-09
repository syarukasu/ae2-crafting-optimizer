package com.syaru.ae2craftingoptimizer.v3.quantum;

/**
 * Classifies how a job entered the unified engine for UI / AQE display while executing on the exact
 * same underlying {@code UnifiedJob} pipeline.
 */
public enum JobOrigin {
    /** Terminal / export-bus / requester standard craft (counts toward standardJobCount). */
    STANDARD_CRAFT,
    /** Explicit /aco order or API v5 BigInteger order (counts toward bigJobCount). */
    BIG_ORDER
}
