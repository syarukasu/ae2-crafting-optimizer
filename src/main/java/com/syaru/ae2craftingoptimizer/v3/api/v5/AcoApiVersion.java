package com.syaru.ae2craftingoptimizer.v3.api.v5;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;

/**
 * Frozen version and limit constants for the ACO v5 unified public API.
 *
 * <p>Designed for soft-dependency integration by AQE and InsaneAE with zero legacy v3 shims.
 */
public final class AcoApiVersion {

    /** Monotonic public contract version (generation break from legacy v3/v4). */
    public static final int API_VERSION = 5;

    /** Maximum quantity supported across planning, submission, and snapshots: {@code 10^1024}. */
    public static final BigInteger MAX_AMOUNT = AmountMath.MAX_AMOUNT;

    private AcoApiVersion() {
    }
}
