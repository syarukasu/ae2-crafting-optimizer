package com.syaru.ae2craftingoptimizer.order;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoApiVersion;
import java.math.BigInteger;

/**
 * The bounds of an order from the craft amount screen: AE2's own path takes up to
 * {@link Integer#MAX_VALUE} unchanged; anything larger, up to {@code 10^1024}, goes to ACO's planner
 * whole, never rounded or split.
 */
public final class OrderAmounts {
    public static final BigInteger VANILLA_MAX = BigInteger.valueOf(Integer.MAX_VALUE);
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private OrderAmounts() {
    }

    /** Whether {@code amount} is a valid order: positive and at most {@code 10^1024}. */
    public static boolean isOrder(BigInteger amount) {
        return amount != null && amount.signum() > 0 && amount.compareTo(AcoApiVersion.MAX_AMOUNT) <= 0;
    }

    /** Whether AE2's int path cannot carry {@code amount}. */
    public static boolean beyondVanilla(BigInteger amount) {
        return amount.compareTo(VANILLA_MAX) > 0;
    }

    /** {@code amount} for a long field of AE2: itself, or {@link Long#MAX_VALUE} when larger. */
    public static long saturated(BigInteger amount) {
        return amount.compareTo(LONG_MAX) >= 0 ? Long.MAX_VALUE : amount.longValue();
    }
}
