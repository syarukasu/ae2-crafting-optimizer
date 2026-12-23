package com.syaru.ae2craftingoptimizer.api;

import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;

/**
 * Lazily computed flat form of a processing pattern; a marker when not direct ({@code FlatPatterns}). The form holds
 * {@code KeyIndex.GLOBAL} ids, so it is kept with the index's generation it was built under: the pattern object may
 * outlive a server whose ids were released (a world entered again), and a form of another generation is built again.
 */
public interface FlatPatternHolder {
    FlatPattern aco$flat();

    /** The {@code KeyIndex.GLOBAL} generation {@link #aco$flat} was built under. */
    int aco$flatGeneration();

    void aco$flat(FlatPattern flat, int generation);
}
