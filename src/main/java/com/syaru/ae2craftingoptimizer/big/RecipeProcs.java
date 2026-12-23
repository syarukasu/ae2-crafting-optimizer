package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * The processes of a recipe graph: one per pattern of a key, in the service's order (the order AE2 tries them in):
 * the node it makes, how many of the node's key one craft makes, and its range of input edges ({@link RecipeEdges}).
 * A process is excluded where it makes none of its key net: no output of the key, or slots that take back at least
 * as much of the key as a craft makes ({@link RecipeGraph#net}, kept per process once the graph is compiled).
 */
record RecipeProcs(ObjectArrayList<IPatternDetails> patterns, IntArrayList owners, IntArrayList edgeFrom,
        IntArrayList edgeTo, ObjectArrayList<Yield> yields, BitSet excluded) {
    static RecipeProcs empty() {
        return new RecipeProcs(new ObjectArrayList<>(), new IntArrayList(), new IntArrayList(), new IntArrayList(),
                new ObjectArrayList<>(), new BitSet());
    }

    /** What one craft makes of the process's key, and that net of what its slots take of it (null until compiled). */
    record Yield(BigInteger made, BigInteger net) {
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

    BigInteger made(int proc) {
        return yields.get(proc).made();
    }

    /** What one craft makes of the key net ({@link RecipeGraph#net}). */
    BigInteger net(int proc) {
        return yields.get(proc).net();
    }

    boolean usable(int proc) {
        return !excluded.get(proc);
    }
}
