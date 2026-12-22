package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/** A whole pass's amounts, one array per kind ({@link RecipeTable}). */
final class RecipeDenseTable extends RecipeTable {
    private final BigInteger[][] values = new BigInteger[KINDS][];

    RecipeDenseTable(RecipeGraph graph) {
        super(graph.nodes());
        for (int kind = 0; kind < KINDS; kind++) {
            values[kind] = new BigInteger[kind == CRAFTS ? graph.procs().size() : graph.size()];
        }
    }

    @Override
    BigInteger get(int kind, int index) {
        return get(values[kind], index);
    }

    @Override
    void put(int kind, int index, BigInteger value) {
        values[kind][index] = value;
    }
}
