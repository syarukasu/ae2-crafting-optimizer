package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Argument checks shared by the v5 value types: exact amounts are never rounded or truncated. */
final class AcoAmounts {
    private AcoAmounts() {
    }

    static BigInteger positive(final BigInteger value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
        return value;
    }

    static BigInteger nonNegative(final BigInteger value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() < 0) {
            throw new IllegalArgumentException(name + " must be non-negative: " + value);
        }
        return value;
    }

    /** An unmodifiable copy, in order, of the entries with a key and a positive amount. */
    static <K> Map<K, BigInteger> positiveEntries(final Map<K, BigInteger> map) {
        final Map<K, BigInteger> copy = new LinkedHashMap<>();
        if (map != null) {
            for (final Map.Entry<K, BigInteger> entry : map.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue().signum() > 0) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return Collections.unmodifiableMap(copy);
    }
}
