package com.syaru.ae2craftingoptimizer.runtime;

import java.math.BigInteger;

/** The listing rule for BigInteger rows: absent or non-positive is 0, beyond 64 bits is Long.MAX_VALUE. */
public final class InfinityRows {
    private InfinityRows() {
    }

    public static long clamp(BigInteger amount) {
        if (amount == null || amount.signum() <= 0) {
            return 0L;
        }
        return amount.bitLength() < 64 ? amount.longValue() : Long.MAX_VALUE;
    }
}
