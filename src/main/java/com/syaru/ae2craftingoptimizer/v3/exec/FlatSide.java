package com.syaru.ae2craftingoptimizer.v3.exec;

import java.util.Arrays;
import java.util.Objects;

/**
 * One side (inputs or outputs) of a {@link FlatPattern}: merged key IDs with the positive amount of
 * each per single execution, in parallel primitive arrays exposed only through indexed accessors.
 */
public final class FlatSide {
    private final int[] keyIds;
    private final long[] amounts;
    private final boolean exact;

    private FlatSide(final int[] keyIds, final long[] amounts, final boolean exact) {
        this.keyIds = keyIds;
        this.amounts = amounts;
        this.exact = exact;
    }

    /**
     * Copies {@code keyIds} and {@code amounts} into a new side whose slots each take exactly their one
     * key.
     *
     * @param keyIds merged key IDs (unique)
     * @param amounts positive amount per single execution, one per key
     * @return immutable side
     */
    public static FlatSide of(final int[] keyIds, final long[] amounts) {
        return of(keyIds, amounts, true);
    }

    /**
     * Copies {@code keyIds} and {@code amounts} into a new side.
     *
     * @param keyIds merged key IDs (unique)
     * @param amounts positive amount per single execution, one per key
     * @param exact {@code true} if every slot takes exactly its one key; {@code false} if a slot has
     *        alternatives or fuzzy matches, so the keys here are only the first choices
     * @return immutable side
     */
    public static FlatSide of(final int[] keyIds, final long[] amounts, final boolean exact) {
        Objects.requireNonNull(keyIds, "keyIds");
        Objects.requireNonNull(amounts, "amounts");
        if (keyIds.length != amounts.length) {
            throw new IllegalArgumentException("key/amount length mismatch");
        }
        for (final long amount : amounts) {
            if (amount <= 0L) {
                throw new IllegalArgumentException("amounts must be positive: " + amount);
            }
        }
        return new FlatSide(Arrays.copyOf(keyIds, keyIds.length), Arrays.copyOf(amounts, amounts.length), exact);
    }

    /** Whether every slot takes exactly its one key (no alternatives, no fuzzy match). */
    public boolean exact() {
        return this.exact;
    }

    public int count() {
        return this.keyIds.length;
    }

    public int keyId(final int index) {
        return this.keyIds[index];
    }

    public long amount(final int index) {
        return this.amounts[index];
    }
}
