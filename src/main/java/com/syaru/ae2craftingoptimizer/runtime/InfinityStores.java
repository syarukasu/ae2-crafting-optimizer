package com.syaru.ae2craftingoptimizer.runtime;

/**
 * Generation of the ExtendedAE Plus storage registry. The UUID to {@code InfinityDataStorage} table
 * changes only through {@code updateCell}, {@code removeCell}, (1.6.4) {@code getOrCreateCell} and a new manager;
 * each bumps this counter, so a storage cached by a cell stays valid exactly while the generation is unchanged.
 */
public final class InfinityStores {
    /** A generation no cache ever saw. */
    public static final long UNSEEN = Long.MIN_VALUE;
    private static long generation;

    private InfinityStores() {
    }

    public static long generation() {
        return generation;
    }

    public static void bump() {
        generation++;
    }
}
