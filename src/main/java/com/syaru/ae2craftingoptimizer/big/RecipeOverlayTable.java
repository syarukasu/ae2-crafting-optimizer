package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.math.BigInteger;

/**
 * A probe's amounts over the pass it probes ({@link RecipeTable}): only what the probe changes is kept, so a probe
 * costs what it touches, never a copy of the whole pass. Its demand, lacks and crafts are the probe's own (the probed
 * crafts and what they set off); its pools and floors start from the pass's. It lists the nodes whose demand it starts
 * ({@link #fresh}), the nodes the probe visits.
 */
final class RecipeOverlayTable extends RecipeTable {
    private final RecipeTable parent;
    private final Long2ObjectOpenHashMap<BigInteger> values = new Long2ObjectOpenHashMap<>();
    private final IntArrayList fresh = new IntArrayList();

    RecipeOverlayTable(RecipeTable parent, RecipeNodes nodes) {
        super(nodes);
        this.parent = parent;
    }

    private static long slot(int kind, int index) {
        return (long) kind << Integer.SIZE | index;
    }

    @Override
    BigInteger get(int kind, int index) {
        BigInteger value = values.get(slot(kind, index));
        if (value != null) {
            return value;
        }
        return kind == POOL || kind == FLOOR ? parent.get(kind, index) : BigInteger.ZERO;
    }

    @Override
    void put(int kind, int index, BigInteger value) {
        if (values.put(slot(kind, index), value) == null && kind == DEMAND) {
            fresh.add(index);
        }
    }

    /** The nodes this probe gave demand to, in the order it first did. */
    IntArrayList fresh() {
        return fresh;
    }
}
