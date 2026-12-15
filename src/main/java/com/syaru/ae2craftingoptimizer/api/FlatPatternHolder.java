package com.syaru.ae2craftingoptimizer.api;

import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;

/** Lazily computed flat form of a processing pattern; a marker when not direct ({@code FlatPatterns}). */
public interface FlatPatternHolder {
    FlatPattern aco$flat();

    void aco$flat(FlatPattern flat);
}
