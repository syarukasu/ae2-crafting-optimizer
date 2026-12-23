package com.syaru.ae2craftingoptimizer.unified;

import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * The keys one slow-lane copy took in a way {@link ReservedTakes} keeps off the job's needs: as a choice's primary
 * input, as a substitute, and of these the ones the slot could never have had otherwise (taken as the plan meant).
 */
final class KeptKeys {
    private final IntArrayList chosen = new IntArrayList();
    private final IntArrayList substituted = new IntArrayList();
    private final IntArrayList giving = new IntArrayList();

    void clear() {
        chosen.clear();
        substituted.clear();
        giving.clear();
    }

    /** The copy took key {@code id} as a choice's primary input ({@code first}) or as a substitute. */
    void took(int id, boolean first, boolean asMeant) {
        add(first ? chosen : substituted, id);
        if (asMeant) {
            add(giving, id);
        }
    }

    int size(boolean first) {
        return (first ? chosen : substituted).size();
    }

    int id(boolean first, int index) {
        return (first ? chosen : substituted).getInt(index);
    }

    boolean asMeant(int id) {
        return giving.contains(id);
    }

    private static void add(IntArrayList kept, int id) {
        if (!kept.contains(id)) {
            kept.add(id);
        }
    }
}
