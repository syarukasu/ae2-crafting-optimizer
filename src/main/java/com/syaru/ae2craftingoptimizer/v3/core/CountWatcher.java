package com.syaru.ae2craftingoptimizer.v3.core;

/**
 * Observes one {@link BigCountTable}'s keys turning positive or zero, so an index over the held keys
 * stays exact without scanning the table ({@link BigCountTable#watch}). Called after the slot changed.
 */
public interface CountWatcher {
    /** Watches nothing. */
    CountWatcher NONE = new CountWatcher() {
    };

    /** The slot went from zero to a positive count. */
    default void positive(int id) {
    }

    /** The slot went from a positive count to zero. */
    default void zero(int id) {
    }

    /** Every slot was reset to zero at once ({@link BigCountTable#clearAll}). */
    default void cleared() {
    }
}
