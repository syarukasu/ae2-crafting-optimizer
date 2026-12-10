package com.syaru.ae2craftingoptimizer.v3.core;

import java.util.Arrays;

/**
 * Per-key bookkeeping of a {@link BigCountTable}: argument checks and, for each key, the table's
 * version at the key's last change, so a reader waiting on one key compares that key alone.
 */
final class TableKeys {
    private long[] versions = new long[0];

    /** Records that {@code id} changed at table version {@code version}. */
    void changed(final int id, final long version) {
        if (id >= this.versions.length) {
            this.versions = Arrays.copyOf(this.versions, Math.max(id + 1, this.versions.length * 2));
        }
        this.versions[id] = version;
    }

    /** The table version at {@code id}'s last change; 0 if it never changed. */
    long version(final int id) {
        return id >= 0 && id < this.versions.length ? this.versions[id] : 0L;
    }

    static void requireNonNegative(final long value, final String label) {
        if (value < 0L) {
            throw new IllegalArgumentException(label + " must be non-negative: " + value);
        }
    }

    static void requireValidId(final int id) {
        if (id < 0) {
            throw new IllegalArgumentException("keyId must be non-negative: " + id);
        }
    }
}
