package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;

/** Frozen version and bound constants for the ACO v5 ecosystem contract. */
public final class AcoApiVersion {

    public static final int API_VERSION = 5;
    public static final BigInteger MAX_AMOUNT = BigInteger.TEN.pow(1024);

    private AcoApiVersion() {
    }
}
