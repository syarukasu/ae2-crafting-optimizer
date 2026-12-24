package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.BitSet;

/**
 * Server-wide dense ids of the patterns that v3 jobs run, each with its flat form for the v3 executor.
 * Like the key ids of {@code KeyIndex.GLOBAL}, they stay valid when a job's CPU moves between grids, and like them
 * they are forgotten when the server stops ({@link ServerIds}). Server thread only.
 */
public final class PatternIds {
    private static final KeyIndex<IPatternDetails> IDS = new KeyIndex<>();
    private static final ObjectArrayList<FlatPattern> FLATS = new ObjectArrayList<>();
    /** What a craft gives back of its own inputs, by pattern id; null where nobody asked yet. */
    private static final ObjectArrayList<FlatSide> RETURNED = new ObjectArrayList<>();

    private static final BitSet LOOSE = new BitSet();

    private PatternIds() {
    }

    /** The id of {@code details}, assigning one (and building its flat form) on first sight. */
    public static int id(IPatternDetails details) {
        int id = IDS.idOf(details);
        while (FLATS.size() <= id) {
            FLATS.add(null);
        }
        if (FLATS.get(id) == null) {
            FLATS.set(id, Flats.of(id, details));
        }
        return id;
    }

    /** From now on the pattern's slots take more than their listed key (a tear card in a provider of it). */
    static void loosen(int id) {
        if (!LOOSE.get(id)) {
            LOOSE.set(id);
            FLATS.set(id, FLATS.get(id).loose());
        }
    }

    /** Whether {@code details} was loosened ({@link #loosen}). */
    static boolean loose(IPatternDetails details) {
        int id = LOOSE.isEmpty() ? -1 : IDS.lookup(details);
        return id >= 0 && LOOSE.get(id);
    }

    /** The pattern of {@code id}, or null. */
    public static IPatternDetails details(int id) {
        return id >= 0 && id < IDS.size() ? IDS.keyOf(id) : null;
    }

    /** Forgets every pattern and its flat form, once no job runs any more (the server stopped): ids start from 0 again. */
    static void clear() {
        IDS.clear();
        FLATS.clear();
        RETURNED.clear();
        LOOSE.clear();
    }

    /**
     * What a craft of the pattern {@code id} gives back of its own input keys ({@link Flats#returned}), asked of the
     * pattern once: a crafting pattern runs its recipe to answer.
     */
    static FlatSide returned(int id) {
        while (RETURNED.size() <= id) {
            RETURNED.add(null);
        }
        FlatSide known = RETURNED.get(id);
        if (known == null) {
            known = Flats.returned(details(id), flat(id));
            RETURNED.set(id, known);
        }
        return known;
    }

    /** The flat form of {@code id}, or null. */
    public static FlatPattern flat(int id) {
        return id >= 0 && id < FLATS.size() ? FLATS.get(id) : null;
    }
}
