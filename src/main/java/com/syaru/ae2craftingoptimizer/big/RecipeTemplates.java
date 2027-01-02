package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.math.BigInteger;

/**
 * What each slot of a recipe graph takes of its key for its units (one per craft and multiplier): {@code items} per unit,
 * or, of a tool a craft leaves worn ({@link ToolUses}), one item for {@code uses} units. A craft takes the units of its
 * slot at once, so a slot whose multiplier is {@code m} holds {@code m} tools in every craft: its tools are counted per
 * lane, {@link ToolLanes}.
 */
record RecipeTemplates(LongArrayList items, LongArrayList uses, LongArrayList lanes) {
    static RecipeTemplates empty() {
        return new RecipeTemplates(new LongArrayList(), new LongArrayList(), new LongArrayList());
    }

    /**
     * The next slot: {@code each} items per unit, an item lasting {@code lasts} units (one item per unit then), {@code lanes}
     * units per craft.
     */
    void add(long each, long lasts, long lanes) {
        items.add(each);
        uses.add(lasts);
        this.lanes.add(lanes);
    }

    /** The items slot {@code edge} takes for {@code units}, worn tools whole ones. */
    BigInteger items(int edge, BigInteger units) {
        long lasts = uses.getLong(edge);
        return lasts > 1 ? ToolLanes.tools(units, lanes.getLong(edge), lasts)
                : units.multiply(BigInteger.valueOf(items.getLong(edge)));
    }

    /** The items slot {@code edge} takes for {@code units}, in long arithmetic. */
    long items(int edge, long units) {
        long lasts = uses.getLong(edge);
        return lasts > 1 ? Exact.clamp(ToolLanes.tools(BigInteger.valueOf(units), lanes.getLong(edge), lasts))
                : Exact.times(units, items.getLong(edge));
    }

    /** The units slot {@code edge} meets from {@code held} items. */
    BigInteger units(int edge, BigInteger held) {
        long lasts = uses.getLong(edge);
        return lasts > 1 ? ToolLanes.units(held, lanes.getLong(edge), lasts)
                : held.divide(BigInteger.valueOf(items.getLong(edge)));
    }

    /** The items one unit of slot {@code edge} takes, in floating point. */
    double each(int edge) {
        return (double) items.getLong(edge) / uses.getLong(edge);
    }
}