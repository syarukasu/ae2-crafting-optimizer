package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.math.BigInteger;

/**
 * What each slot of a recipe graph takes of its key for its units (one per craft and multiplier): {@code items} per unit,
 * or, of a tool a craft leaves worn ({@link ToolUses}), one item for {@code uses} units.
 */
record RecipeTemplates(LongArrayList items, LongArrayList uses) {
    static RecipeTemplates empty() {
        return new RecipeTemplates(new LongArrayList(), new LongArrayList());
    }

    /** The next slot: {@code each} items per unit, an item lasting {@code lasts} units (one item per unit then). */
    void add(long each, long lasts) {
        items.add(each);
        uses.add(lasts);
    }

    /** The items slot {@code edge} takes for {@code units}, a worn tool a whole one. */
    BigInteger items(int edge, BigInteger units) {
        long lasts = uses.getLong(edge);
        return lasts > 1 ? Exact.ceilDiv(units, BigInteger.valueOf(lasts))
                : units.multiply(BigInteger.valueOf(items.getLong(edge)));
    }

    /** The items slot {@code edge} takes for {@code units}, in long arithmetic. */
    long items(int edge, long units) {
        long lasts = uses.getLong(edge);
        long worn = units / lasts + (units % lasts > 0 ? 1 : 0);
        return lasts > 1 ? worn : Exact.times(units, items.getLong(edge));
    }

    /** The units slot {@code edge} meets from {@code held} items. */
    BigInteger units(int edge, BigInteger held) {
        long lasts = uses.getLong(edge);
        return lasts > 1 ? held.multiply(BigInteger.valueOf(lasts)) : held.divide(BigInteger.valueOf(items.getLong(edge)));
    }

    /** The items one unit of slot {@code edge} takes, in floating point. */
    double each(int edge) {
        return (double) items.getLong(edge) / uses.getLong(edge);
    }
}