package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.BitSet;

/**
 * The processes of a recipe graph: one per pattern of a key, in the service's order (the order AE2 tries them in):
 * the node it makes, how many of the node's key one craft makes, and its range of input edges ({@link RecipeEdges}).
 * A process is excluded where it makes none of its key net: no output of the key, or slots that take back at least
 * as much of the key as a craft makes ({@link RecipeGraph#net}).
 */
record RecipeProcs(ObjectArrayList<IPatternDetails> patterns, IntArrayList owners, IntArrayList edgeFrom,
        IntArrayList edgeTo, LongArrayList made, BitSet excluded) {
    static RecipeProcs empty() {
        return new RecipeProcs(new ObjectArrayList<>(), new IntArrayList(), new IntArrayList(), new IntArrayList(),
                new LongArrayList(), new BitSet());
    }

    int size() {
        return patterns.size();
    }

    IPatternDetails pattern(int proc) {
        return patterns.get(proc);
    }

    int owner(int proc) {
        return owners.getInt(proc);
    }

    int from(int proc) {
        return edgeFrom.getInt(proc);
    }

    int to(int proc) {
        return edgeTo.getInt(proc);
    }

    long made(int proc) {
        return made.getLong(proc);
    }

    boolean usable(int proc) {
        return !excluded.get(proc);
    }
}
