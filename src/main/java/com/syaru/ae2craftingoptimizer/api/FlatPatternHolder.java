package com.syaru.ae2craftingoptimizer.api;

import com.syaru.ae2craftingoptimizer.runtime.FlatPattern;

/** Lazily computed flat form of a processing pattern; {@link FlatPattern#NONE} when ineligible. */
public interface FlatPatternHolder {
    FlatPattern aco$flat();

    void aco$flat(FlatPattern flat);
}
