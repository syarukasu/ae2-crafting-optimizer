package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;

/**
 * The nodes of a compiled DAG in topological order (0 is the root, every parent precedes its children):
 * the key, the single pattern that makes it (null for a leaf or a level emitter), how many of the key one
 * craft makes, the template amount every consumer requests it in (0 when consumers disagree), AE2's
 * amount per byte, and the kind flags.
 */
record DagNodes(AEKey[] keys, IPatternDetails[] patterns, long[] out, long[] template, int[] perByte, int[] flags) {
    /** The network emits the key (a level emitter): its patterns are never expanded. */
    static final int EMIT = 1;
    /** The key has exactly one pattern. */
    static final int CRAFT = 2;
    /** Consumers request the key in different template amounts. */
    static final int MIXED = 4;
    /** Every request of the key through an edge adds a whole number of bytes. */
    static final int INTEGRAL = 8;

    int size() {
        return keys.length;
    }

    boolean is(int node, int flag) {
        return (flags[node] & flag) != 0;
    }
}
