package com.syaru.ae2craftingoptimizer.api;

/** A chunk generation counter, bumped whenever a block, block entity or machine side config changes. */
public interface ChunkGenHolder {
    int aco$gen();

    void aco$bump();
}
