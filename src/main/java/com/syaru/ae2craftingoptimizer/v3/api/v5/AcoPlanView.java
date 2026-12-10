package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Exact BigInteger view of a crafting plan for soft dependencies (InsaneAE, CrazyAE Bridge, AQE). */
public final class AcoPlanView<P> {

    private final BigInteger exactBytes;
    private final boolean simulation;
    private final Map<P, BigInteger> patternTimes;

    public AcoPlanView(
            final BigInteger exactBytes,
            final boolean simulation,
            final Map<P, BigInteger> patternTimes) {
        this.exactBytes = requireNonNegative(exactBytes, "exactBytes");
        this.simulation = simulation;
        final Map<P, BigInteger> copy = new LinkedHashMap<>();
        if (patternTimes != null) {
            for (final Map.Entry<P, BigInteger> entry : patternTimes.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue().signum() > 0) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        this.patternTimes = Collections.unmodifiableMap(copy);
    }

    public BigInteger exactBytes() {
        return this.exactBytes;
    }

    public boolean simulation() {
        return this.simulation;
    }

    public Map<P, BigInteger> patternTimes() {
        return this.patternTimes;
    }

    private static BigInteger requireNonNegative(final BigInteger value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() < 0) {
            throw new IllegalArgumentException(name + " must be non-negative: " + value);
        }
        return value;
    }
}
